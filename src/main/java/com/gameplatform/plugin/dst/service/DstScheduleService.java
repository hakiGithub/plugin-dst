package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.extension.ScheduleResource;
import com.gameplatform.plugin.dst.extension.ScheduleSpec;
import com.gameplatform.plugin.extension.ExtensionClient;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 定时备份调度器（ADR-0004：插件自管线程池，不依赖子容器 @Scheduled）。
 *
 * <p>每分钟检查一次所有启用的调度配置：当前时刻到达 backupHour 且当日未触发过，
 * 则提交 backup 任务（出现在平台任务中心，复用超时/日志/互斥能力），
 * 并按 keepCount 保留。lastRunDate 持久化在 ScheduleResource，防插件重启后同日重复触发。
 *
 * <p>生命周期：由 Spring 子容器管理（@PostConstruct/@PreDestroy），
 * 插件加载时启动、卸载时释放线程池。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstScheduleService {

    /** 触发检查间隔（分钟）——到达 backupHour 后的前 1 分钟窗口内触发 */
    private static final long CHECK_INTERVAL_MIN = 1;

    private final ExtensionClient extensionClient;
    private final TaskService taskService;

    private ScheduledExecutorService scheduler;

    @PostConstruct
    public void start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dst-schedule");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::tick, 1, CHECK_INTERVAL_MIN, TimeUnit.MINUTES);
        log.info("[DST] 定时备份调度器已启动（每 {} 分钟检查）", CHECK_INTERVAL_MIN);
    }

    @PreDestroy
    public void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            log.info("[DST] 定时备份调度器已停止");
        }
    }

    private void tick() {
        try {
            for (ScheduleResource resource : extensionClient.listAll(ScheduleResource.class)) {
                ScheduleSpec spec = resource.getSpec();
                if (spec == null || !Boolean.TRUE.equals(spec.getEnabled()) || spec.getInstanceId() == null) {
                    continue;
                }
                int hour = spec.getBackupHour() == null ? 4 : spec.getBackupHour();
                String today = LocalDate.now().toString();
                if (LocalTime.now().getHour() == hour && !today.equals(spec.getLastRunDate())) {
                    triggerBackup(resource, spec, today);
                }
            }
        } catch (Exception e) {
            log.error("[DST] 定时备份检查异常", e);
        }
    }

    private void triggerBackup(ScheduleResource resource, ScheduleSpec spec, String today) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("instanceId", spec.getInstanceId());
            payload.put("action", "backup");
            payload.put("keepCount", spec.getKeepCount());
            String taskId = taskService.submit(TaskSubmitRequest.builder()
                    .taskType("backup")
                    .source("DST")
                    .scopeType("INSTANCE")
                    .scopeKey(String.valueOf(spec.getInstanceId()))
                    .payload(payload)
                    .build());
            log.info("[DST] 定时备份已提交: instanceId={}, taskId={}", spec.getInstanceId(), taskId);
        } finally {
            // 无论提交成败都记录日期，避免同一分钟内反复重试
            spec.setLastRunDate(today);
            try {
                extensionClient.update(resource);
            } catch (Exception e) {
                log.warn("[DST] 更新调度配置失败: {}", e.getMessage());
            }
        }
    }

    // ========== 配置 CRUD（供控制器使用） ==========

    public ScheduleSpec getSchedule(Long instanceId) {
        Optional<ScheduleResource> existing = find(instanceId);
        if (existing.isPresent()) {
            return existing.get().getSpec();
        }
        ScheduleSpec spec = new ScheduleSpec();
        spec.setInstanceId(instanceId);
        return spec;
    }

    public ScheduleSpec saveSchedule(Long instanceId, ScheduleSpec update) {
        update.setInstanceId(instanceId);
        if (update.getEnabled() == null) {
            update.setEnabled(Boolean.FALSE);
        }
        if (update.getBackupHour() == null || update.getBackupHour() < 0 || update.getBackupHour() > 23) {
            throw new IllegalArgumentException("backupHour 取值 0-23");
        }
        if (update.getKeepCount() == null || update.getKeepCount() < 0) {
            update.setKeepCount(10);
        }
        Optional<ScheduleResource> existing = find(instanceId);
        if (existing.isPresent()) {
            ScheduleResource resource = existing.get();
            resource.setSpec(update);
            extensionClient.update(resource);
        } else {
            ScheduleResource resource = new ScheduleResource();
            resource.setName("schedule-" + instanceId);
            resource.setSpec(update);
            extensionClient.create(resource);
        }
        return update;
    }

    private Optional<ScheduleResource> find(Long instanceId) {
        return extensionClient.listAll(ScheduleResource.class).stream()
                .filter(r -> r.getSpec() != null && instanceId.equals(r.getSpec().getInstanceId()))
                .findFirst();
    }
}
