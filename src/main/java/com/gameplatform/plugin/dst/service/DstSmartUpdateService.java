package com.gameplatform.plugin.dst.service;

import com.gameplatform.common.result.PageResult;
import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.extension.SmartUpdateResource;
import com.gameplatform.plugin.dst.extension.SmartUpdateSpec;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.extension.ExtensionClient;
import com.gameplatform.plugin.schedule.ScheduleCreateRequest;
import com.gameplatform.plugin.schedule.ScheduleQuery;
import com.gameplatform.plugin.schedule.ScheduleService;
import com.gameplatform.plugin.schedule.ScheduleUpdateRequest;
import com.gameplatform.plugin.schedule.ScheduleVO;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskResult;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能更新（ADR-0007）：每日定时检查版本，仅当实例无人在线时自动更新并重启。
 *
 * <p>职责划分：
 * <ul>
 *   <li>版本检测 → {@link DstVersionService}</li>
 *   <li>每日触发 → 平台 ScheduleService 计划（handlerKey = {@link #HANDLER_KEY}，
 *       cron "0 m H * * ?"），本类负责配置与计划的同步（ADR-0008）</li>
 *   <li>无人判定 → {@link #countOnlinePlayers}（控制台注入 GetClientTable 计数；
 *       单一数据源接缝，player-domain/01 落地后切读采样快照）</li>
 *   <li>有人在线 → 内部等待线程每 5 分钟复查，变无人后执行（当日有效，跨日放弃）</li>
 *   <li>执行 → 提交既有 game-update 任务并轮询，成功后 restartInstance</li>
 * </ul>
 *
 * <p>实例删除后的残留计划采用"自清理"：触发时发现实例不存在，
 * 删除自己的平台计划与配置（PluginContext 不暴露子容器，PF4J 扩展类无法注入 Bean）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstSmartUpdateService {

    /** 定时处理器 key（SmartUpdateScheduleHandler 与计划定义共同引用） */
    public static final String HANDLER_KEY = "dst-smart-update";

    private static final String PLAN_NAME_PREFIX = HANDLER_KEY + "-";
    /** 更新任务轮询等待（game-update 超时 15 分钟 + 余量） */
    private static final long UPDATE_POLL_TIMEOUT_MS = 20 * 60 * 1000L;
    private static final long UPDATE_POLL_INTERVAL_MS = 15_000L;
    /** 无人等待复查间隔（分钟），对齐玩家采样节拍 */
    private static final long WAIT_RECHECK_MINUTES = 5L;
    /** 从日志数字提取 */
    private static final Pattern NUMBER_RE = Pattern.compile("\\d+");

    private final ExtensionClient extensionClient;
    private final TaskService taskService;
    private final ScheduleService scheduleService;
    private final InstanceQueryService instanceQueryService;
    private final DstVersionService versionService;
    private final DstConsoleService consoleService;
    private final DstInstanceSupport instanceSupport;

    /** 无人等待循环：instanceId → 复查 future（存在即表示在等待） */
    private final Map<Long, ScheduledFuture<?>> waiters = new ConcurrentHashMap<>();
    private ScheduledExecutorService waiterExecutor;

    @PostConstruct
    public void start() {
        waiterExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dst-smart-update-wait");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void stop() {
        if (waiterExecutor != null) {
            waiterExecutor.shutdownNow();
        }
    }

    // ========== 配置 CRUD（供控制器使用） ==========

    public SmartUpdateSpec getConfig(Long instanceId) {
        Optional<SmartUpdateResource> existing = findConfig(instanceId);
        if (existing.isPresent()) {
            return existing.get().getSpec();
        }
        SmartUpdateSpec spec = new SmartUpdateSpec();
        spec.setInstanceId(instanceId);
        return spec;
    }

    /**
     * 保存配置并同步平台计划：启用则 upsert 计划，停用则删除计划。
     */
    public SmartUpdateSpec saveConfig(Long instanceId, SmartUpdateSpec update) {
        update.setInstanceId(instanceId);
        if (update.getEnabled() == null) {
            update.setEnabled(Boolean.FALSE);
        }
        if (update.getHour() == null || update.getHour() < 0 || update.getHour() > 23) {
            throw new IllegalArgumentException("hour 取值 0-23");
        }
        if (update.getMinute() == null || update.getMinute() < 0 || update.getMinute() > 59) {
            throw new IllegalArgumentException("minute 取值 0-59");
        }
        Optional<SmartUpdateResource> existing = findConfig(instanceId);
        if (existing.isPresent()) {
            SmartUpdateResource resource = existing.get();
            resource.setSpec(update);
            extensionClient.update(resource);
        } else {
            SmartUpdateResource resource = new SmartUpdateResource();
            resource.setName("smart-update-" + instanceId);
            resource.setSpec(update);
            extensionClient.create(resource);
        }
        try {
            syncSchedule(update);
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "同步智能更新计划失败: " + e.getMessage(), e);
        }
        return update;
    }

    /** 启用 upsert 平台计划；停用删除计划 */
    private void syncSchedule(SmartUpdateSpec spec) {
        String existingId = findPlanId(spec.getInstanceId());
        if (Boolean.TRUE.equals(spec.getEnabled())) {
            String cron = String.format("0 %d %d * * ?", spec.getMinute(), spec.getHour());
            if (existingId == null) {
                scheduleService.create(ScheduleCreateRequest.builder()
                        .name(PLAN_NAME_PREFIX + spec.getInstanceId())
                        .handlerKey(HANDLER_KEY)
                        .cron(cron)
                        .payload(Map.of("instanceId", spec.getInstanceId()))
                        .enabled(Boolean.TRUE)
                        .build());
                log.info("[DST] 智能更新计划已创建: instanceId={}, cron={}", spec.getInstanceId(), cron);
            } else {
                ScheduleUpdateRequest req = new ScheduleUpdateRequest();
                req.setCron(cron);
                req.setPayload(Map.of("instanceId", spec.getInstanceId()));
                scheduleService.update(existingId, req);
                scheduleService.enable(existingId);
                log.info("[DST] 智能更新计划已更新: instanceId={}, cron={}", spec.getInstanceId(), cron);
            }
        } else if (existingId != null) {
            scheduleService.delete(existingId);
            log.info("[DST] 智能更新计划已删除（配置停用）: instanceId={}", spec.getInstanceId());
        }
    }

    private String findPlanId(Long instanceId) {
        try {
            PageResult<ScheduleVO> page = scheduleService.list(ScheduleQuery.builder()
                    .handlerKey(HANDLER_KEY).page(1).size(100).build());
            if (page == null || page.getRecords() == null) {
                return null;
            }
            return page.getRecords().stream()
                    .filter(p -> p.getPayload() != null
                            && instanceId.equals(asLong(p.getPayload().get("instanceId"))))
                    .map(ScheduleVO::getId)
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            log.warn("[DST] 查询智能更新计划失败: instanceId={}, {}", instanceId, e.getMessage());
            return null;
        }
    }

    private static Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 实例残留自清理：删除平台计划与配置（触发时发现实例不存在时调用）。
     */
    public void cleanupInstance(Long instanceId) {
        String planId = findPlanId(instanceId);
        if (planId != null) {
            try {
                scheduleService.delete(planId);
                log.info("[DST] 已清理失效实例的智能更新计划: instanceId={}", instanceId);
            } catch (Exception e) {
                log.warn("[DST] 清理智能更新计划失败: instanceId={}, {}", instanceId, e.getMessage());
            }
        }
        findConfig(instanceId).ifPresent(r -> {
            try {
                extensionClient.deleteById(SmartUpdateResource.class, r.getId());
            } catch (Exception e) {
                log.warn("[DST] 清理智能更新配置失败: instanceId={}, {}", instanceId, e.getMessage());
            }
        });
        cancelWaiter(instanceId);
    }

    private Optional<SmartUpdateResource> findConfig(Long instanceId) {
        return extensionClient.listAll(SmartUpdateResource.class).stream()
                .filter(r -> r.getSpec() != null && instanceId.equals(r.getSpec().getInstanceId()))
                .findFirst();
    }

    // ========== 检查与执行（定时处理器入口） ==========

    /**
     * 定时/手动检查入口：版本检查 → 无人判定 → 更新或转入等待。
     */
    public TaskResult checkAndMaybeUpdate(TaskContext ctx, Long instanceId) {
        DstVersionService.UpdateCheck check = versionService.check(instanceId);
        recordCheck(instanceId, check);
        ctx.log("版本检查: local=" + check.localVersion() + ", server=" + check.serverVersion()
                + " — " + check.message());
        if (check.localVersion() == null) {
            return TaskResult.failure(check.message());
        }
        if (check.serverVersion() == null) {
            return TaskResult.failure(check.message());
        }
        if (!check.updateAvailable()) {
            return TaskResult.success(Map.of(), check.message());
        }

        int players = countOnlinePlayers(instanceId);
        ctx.log("在线玩家: " + (players < 0 ? "查询失败（按有人在线保守处理）" : players));
        if (players != 0) {
            enqueueWaiter(instanceId);
            return TaskResult.success(Map.of(), "发现新版本 " + check.serverVersion()
                    + "，当前有人在线，已转入无人等待（每 " + WAIT_RECHECK_MINUTES + " 分钟复查，当日有效）");
        }
        return updateAndRestart(instanceId, ctx);
    }

    /**
     * 在线玩家数（无人判定单一数据源接缝；player-domain/01 落地后切读采样快照）。
     *
     * <p>实现：注入 Lua 统计 TheNet:GetClientTable() 中 KU_ 前缀 userid 的条目
     * （服务端自身条目 userid 非 KU_ 前缀，天然排除，等价 DMP 的 [Host] 剔除）。
     *
     * @return 玩家数；查询失败返回 -1（调用方按有人在线保守处理）
     */
    public int countOnlinePlayers(Long instanceId) {
        try {
            DstEnv env = instanceSupport.resolveEnv(instanceId);
            String mark = UUID.randomUUID().toString().substring(0, 8);
            String lua = "local c=0 for i,v in ipairs(TheNet:GetClientTable()) do "
                    + "if v.userid ~= nil and string.sub(v.userid, 1, 3) == 'KU_' then c=c+1 end end print("
                    + DstConsoleService.luaQuote(DstConstants.LOG_MARK_PREFIX + mark + "] PLAYERS ") + " .. c)";
            consoleService.sendCommand(instanceId, lua);

            String needle = DstConstants.LOG_MARK_PREFIX + mark + "] PLAYERS ";
            long deadline = System.currentTimeMillis() + DstConstants.QUERY_TOTAL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(DstConstants.QUERY_POLL_INTERVAL_MS);
                String tail = consoleService.tailServerLog(env, DstConstants.SHARD_MASTER, 40);
                for (String line : tail.split("\n")) {
                    int idx = line.indexOf(needle);
                    if (idx < 0) {
                        continue;
                    }
                    Matcher m = NUMBER_RE.matcher(line.substring(idx + needle.length()));
                    if (m.find()) {
                        return Integer.parseInt(m.group());
                    }
                }
            }
            log.warn("[DST] 在线玩家查询超时未捕获输出: instanceId={}", instanceId);
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        } catch (Exception e) {
            log.warn("[DST] 在线玩家查询失败: instanceId={}, {}", instanceId, e.getMessage());
            return -1;
        }
    }

    /**
     * 执行更新并重启：提交 game-update 任务 → 轮询完成 → restartInstance。
     *
     * <p>更新时无人在线；LGSM update 保持实例运行状态，完成后显式重启加载新版本。
     *
     * @param ctx 定时执行上下文；等待线程路径传 null（日志走 slf4j）
     */
    TaskResult updateAndRestart(Long instanceId, @Nullable TaskContext ctx) {
        log("提交 game-update 任务", ctx);
        String taskId;
        try {
            taskId = taskService.submit(TaskSubmitRequest.builder()
                    .taskType("game-update")
                    .source("DST")
                    .scopeType("INSTANCE")
                    .scopeKey(String.valueOf(instanceId))
                    .payload(Map.of("instanceId", instanceId))
                    .build());
        } catch (Exception e) {
            return TaskResult.failure("提交更新任务失败: " + e.getMessage());
        }

        long deadline = System.currentTimeMillis() + UPDATE_POLL_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            if (ctx != null && (ctx.isCancelled() || ctx.isTimeout())) {
                return TaskResult.failure("已取消或超时（更新任务 " + taskId + " 可能仍在执行）");
            }
            try {
                Thread.sleep(UPDATE_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return TaskResult.failure("等待更新任务时被中断");
            }
            TaskVO task = taskService.getTask(taskId);
            String status = task == null ? null : task.getStatus();
            if ("COMPLETED".equals(status)) {
                log("更新完成，重启实例加载新版本", ctx);
                boolean ok = instanceQueryService.restartInstance(instanceId);
                return ok
                        ? TaskResult.success(Map.of(), "已更新到新版本并重启实例")
                        : TaskResult.failure("更新成功但重启实例失败，请手动重启");
            }
            if ("FAILED".equals(status)) {
                return TaskResult.failure("更新任务失败: " + (task.getErrorMessage() == null
                        ? "未知原因" : task.getErrorMessage()));
            }
            if ("CANCELLED".equals(status)) {
                return TaskResult.failure("更新任务被取消");
            }
            if (ctx != null) {
                ctx.reportProgress(50, "等待更新任务完成...");
            }
        }
        return TaskResult.failure("等待更新任务超时（任务 " + taskId + " 仍在执行，请到任务中心查看）");
    }

    // ========== 无人等待循环 ==========

    /**
     * 有人在线时转入等待：每 5 分钟复查，变无人后执行；跨日放弃。
     */
    private void enqueueWaiter(Long instanceId) {
        LocalDate enqueueDate = LocalDate.now();
        ScheduledFuture<?> future = waiterExecutor.scheduleWithFixedDelay(() -> {
            try {
                if (!LocalDate.now().equals(enqueueDate)) {
                    log.info("[DST] 智能更新等待跨日放弃: instanceId={}", instanceId);
                    recordCheckMessage(instanceId, "无人等待跨日放弃（当日未变无人）");
                    cancelWaiter(instanceId);
                    return;
                }
                int players = countOnlinePlayers(instanceId);
                if (players < 0) {
                    return; // 查询失败，下轮再试
                }
                if (players > 0) {
                    log.debug("[DST] 仍有 {} 人在线，继续等待: instanceId={}", players, instanceId);
                    return;
                }
                log.info("[DST] 实例已无人，执行智能更新: instanceId={}", instanceId);
                TaskResult result = updateAndRestart(instanceId, null);
                recordCheckMessage(instanceId, "无人等待后执行更新: " + result.getMessage());
                log.info("[DST] 智能更新执行完成: instanceId={}, {}", instanceId, result.getMessage());
                // 无论成败都自取消：更新重试由 game-update 任务自身承担，循环不得再触发
                cancelWaiter(instanceId);
            } catch (Exception e) {
                log.error("[DST] 智能更新等待循环异常: instanceId={}", instanceId, e);
            }
        }, WAIT_RECHECK_MINUTES, WAIT_RECHECK_MINUTES, TimeUnit.MINUTES);
        ScheduledFuture<?> prev = waiters.putIfAbsent(instanceId, future);
        if (prev != null) {
            future.cancel(false); // 已有等待循环在跑
        }
    }

    private void cancelWaiter(Long instanceId) {
        ScheduledFuture<?> future = waiters.remove(instanceId);
        if (future != null) {
            future.cancel(false);
        }
    }

    // ========== 检查状态记录（供前端展示） ==========

    private void recordCheck(Long instanceId, DstVersionService.UpdateCheck check) {
        mutateSpec(instanceId, spec -> {
            spec.setLastCheckTime(LocalDateTime.now().toString());
            spec.setLastLocalVersion(check.localVersion());
            spec.setLastServerVersion(check.serverVersion());
            spec.setLastCheckResult(check.message());
        });
    }

    /**
     * 手动版本检查后记录状态（只查不更，供控制器调用）。
     */
    public void recordManualCheck(Long instanceId, DstVersionService.UpdateCheck check) {
        recordCheck(instanceId, check);
    }

    private void recordCheckMessage(Long instanceId, String message) {
        mutateSpec(instanceId, spec -> {
            spec.setLastCheckTime(LocalDateTime.now().toString());
            spec.setLastCheckResult(message);
        });
    }

    private void mutateSpec(Long instanceId, java.util.function.Consumer<SmartUpdateSpec> mutator) {
        try {
            Optional<SmartUpdateResource> existing = findConfig(instanceId);
            if (existing.isEmpty()) {
                return; // 尚未保存过配置（计划仅手动配置后存在），跳过状态记录
            }
            SmartUpdateResource resource = existing.get();
            mutator.accept(resource.getSpec());
            extensionClient.update(resource);
        } catch (Exception e) {
            log.warn("[DST] 记录智能更新检查状态失败: instanceId={}, {}", instanceId, e.getMessage());
        }
    }

    private void log(String message, @Nullable TaskContext ctx) {
        if (ctx != null) {
            ctx.log(message);
        } else {
            log.info("[DST] 智能更新: {}", message);
        }
    }
}
