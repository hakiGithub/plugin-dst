package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.PageResult;
import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.extension.SmartUpdateSpec;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.dst.service.DstSmartUpdateService;
import com.gameplatform.plugin.dst.service.DstVersionService;
import com.gameplatform.plugin.schedule.ScheduleRunQuery;
import com.gameplatform.plugin.schedule.ScheduleRunVO;
import com.gameplatform.plugin.schedule.ScheduleService;
import com.gameplatform.plugin.schedule.ScheduleVO;
import com.gameplatform.plugin.task.TaskLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * DST 定时任务统一管理控制器（ADR-0008）。
 *
 * <p>配置即计划：各类型的开关/参数直接落在平台 ScheduleService 的计划上
 * （payload 携带参数），无 ExtensionClient 配置副本。
 * 计划按 handlerKey = dst-&lt;type&gt; + payload.instanceId 归属实例。
 *
 * <p>类型：backup / restart / announce / startstop / autoReset / keepalive / smartUpdate。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 定时任务", description = "定时备份/重启/公告/启停/智能更新/自动重置/保活的统一管理")
@RestController
@RequestMapping("/api/plugin/dst/schedules")
@RequiredArgsConstructor
@Validated
public class DstScheduleController extends DstBaseController {

    private final DstScheduleAdminService scheduleAdmin;
    private final ScheduleService scheduleService;
    private final DstSmartUpdateService smartUpdateService;
    private final DstVersionService versionService;

    /**
     * 聚合读取：每类型的解析配置 + 平台计划元数据（供运行历史/手动触发）。
     */
    @Operation(summary = "聚合读取全部定时任务配置")
    @GetMapping("/{instanceId}")
    public Result<Map<String, Object>> get(@PathVariable Long instanceId) {
        Map<String, Object> types = new LinkedHashMap<>();
        types.put(DstScheduleAdminService.TYPE_BACKUP, backupConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_RESTART, restartConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_ANNOUNCE, announceConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_STARTSTOP, startStopConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_AUTO_RESET, autoResetConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_KEEPALIVE, keepaliveConfig(instanceId));
        types.put(DstScheduleAdminService.TYPE_SMART_UPDATE, smartUpdateConfig(instanceId));
        return Result.success(Map.of("types", types));
    }

    /**
     * 保存某类型配置（body 结构随类型而异，见 DstScheduleAdminService 各 save 方法）。
     */
    @Operation(summary = "保存定时任务配置", description = "type: backup/restart/announce/startstop/autoReset/keepalive")
    @PutMapping("/{instanceId}/{type}")
    public Result<Void> save(@PathVariable Long instanceId, @PathVariable String type,
                             @RequestBody Map<String, Object> body) {
        switch (type) {
            case DstScheduleAdminService.TYPE_BACKUP -> scheduleAdmin.saveBackupPlan(instanceId,
                    bool(body.get("enabled")), intOf(body.get("hour")), intOf(body.get("minute")),
                    intOf(body.get("keepCount")));
            case DstScheduleAdminService.TYPE_RESTART -> scheduleAdmin.saveRestartPlan(instanceId,
                    bool(body.get("enabled")), intOf(body.get("hour")), intOf(body.get("minute")));
            case DstScheduleAdminService.TYPE_ANNOUNCE -> {
                Object items = body.get("items");
                scheduleAdmin.saveAnnouncePlans(instanceId, items instanceof List<?> list
                        ? list.stream().filter(i -> i instanceof Map).map(i -> (Map<String, Object>) i).toList()
                        : List.of());
            }
            case DstScheduleAdminService.TYPE_STARTSTOP -> scheduleAdmin.saveStartStopPlans(instanceId,
                    strOrNull(body.get("startTime")), strOrNull(body.get("stopTime")));
            case DstScheduleAdminService.TYPE_AUTO_RESET -> scheduleAdmin.saveAutoResetPlan(instanceId,
                    bool(body.get("enabled")), strOrNull(body.get("time")),
                    bool(body.get("force")), longOf(body.get("days"), 3));
            case DstScheduleAdminService.TYPE_KEEPALIVE -> scheduleAdmin.saveKeepalivePlan(instanceId,
                    bool(body.get("enabled")), intOf(body.get("intervalMinutes")));
            default -> throw new IllegalArgumentException("未知定时任务类型: " + type);
        }
        return Result.success();
    }

    /**
     * 手动触发该类型的全部计划（SKIPPED 时计划侧记录，不重复执行）。
     */
    @Operation(summary = "手动触发该类型的全部计划")
    @PostMapping("/{instanceId}/{type}/trigger")
    public Result<List<String>> trigger(@PathVariable Long instanceId, @PathVariable String type) {
        List<String> runIds = new ArrayList<>();
        for (ScheduleVO plan : scheduleAdmin.listPlansForInstance(type, instanceId)) {
            runIds.add(scheduleService.trigger(plan.getId()));
        }
        return Result.success(runIds);
    }

    /** 计划触发记录（分页） */
    @Operation(summary = "查询计划的触发记录")
    @GetMapping("/runs/{planId}")
    public Result<PageResult<ScheduleRunVO>> runs(@PathVariable String planId,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return Result.success(scheduleService.listRuns(ScheduleRunQuery.builder()
                .scheduleId(planId).page(page).size(size).build()));
    }

    /** 触发记录的执行日志 */
    @Operation(summary = "查询触发记录的执行日志")
    @GetMapping("/runlogs/{runId}")
    public Result<List<TaskLog>> runLogs(@PathVariable String runId) {
        return Result.success(scheduleService.getRunLogs(runId));
    }

    // ========== 各类型配置解析（计划 → 前端表单结构） ==========

    private Map<String, Object> backupConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_BACKUP, instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        ScheduleVO plan = plans.stream().findFirst().orElse(null);
        int[] hm = plan == null ? null : DstScheduleAdminService.parseDailyCron(plan.getCron());
        config.put("enabled", plan != null && Boolean.TRUE.equals(plan.getEnabled()));
        config.put("hour", hm == null ? 4 : hm[1]);
        config.put("minute", hm == null ? 0 : hm[0]);
        config.put("keepCount", plan == null || plan.getPayload() == null ? 10
                : intOf(plan.getPayload().get("keepCount")) == null ? 10 : intOf(plan.getPayload().get("keepCount")));
        return withPlans(config, plans);
    }

    private Map<String, Object> restartConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_RESTART, instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        ScheduleVO plan = plans.stream().findFirst().orElse(null);
        int[] hm = plan == null ? null : DstScheduleAdminService.parseDailyCron(plan.getCron());
        config.put("enabled", plan != null && Boolean.TRUE.equals(plan.getEnabled()));
        config.put("hour", hm == null ? 5 : hm[1]);
        config.put("minute", hm == null ? 0 : hm[0]);
        return withPlans(config, plans);
    }

    private Map<String, Object> announceConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_ANNOUNCE, instanceId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (ScheduleVO plan : plans) {
            int interval = DstScheduleAdminService.parseIntervalCron(plan.getCron());
            items.add(new LinkedHashMap<>(Map.of(
                    "content", plan.getPayload() == null ? "" : Objects.toString(plan.getPayload().get("content"), ""),
                    "intervalMinutes", Math.max(interval, 0))));
        }
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("items", items);
        return withPlans(config, plans);
    }

    private Map<String, Object> startStopConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_STARTSTOP, instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        String[] times = {null, null};
        for (ScheduleVO plan : plans) {
            int[] hm = DstScheduleAdminService.parseDailyCron(plan.getCron());
            if (hm == null) {
                continue;
            }
            String time = String.format("%02d:%02d", hm[1], hm[0]);
            if ("stop".equals(Objects.toString(plan.getPayload() == null ? null
                    : plan.getPayload().get("action"), "start"))) {
                times[1] = time;
            } else {
                times[0] = time;
            }
        }
        config.put("startTime", times[0]);
        config.put("stopTime", times[1]);
        return withPlans(config, plans);
    }

    private Map<String, Object> autoResetConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_AUTO_RESET, instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        ScheduleVO plan = plans.stream().findFirst().orElse(null);
        int[] hm = plan == null ? null : DstScheduleAdminService.parseDailyCron(plan.getCron());
        config.put("enabled", plan != null && Boolean.TRUE.equals(plan.getEnabled()));
        config.put("time", hm == null ? "06:00" : String.format("%02d:%02d", hm[1], hm[0]));
        config.put("force", plan != null && plan.getPayload() != null
                && Boolean.parseBoolean(Objects.toString(plan.getPayload().get("force"), "false")));
        config.put("days", plan == null || plan.getPayload() == null ? 3
                : longOf(plan.getPayload().get("days"), 3));
        return withPlans(config, plans);
    }

    private Map<String, Object> keepaliveConfig(Long instanceId) {
        List<ScheduleVO> plans = scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_KEEPALIVE, instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        ScheduleVO plan = plans.stream().findFirst().orElse(null);
        int interval = plan == null ? -1 : DstScheduleAdminService.parseIntervalCron(plan.getCron());
        config.put("enabled", plan != null && Boolean.TRUE.equals(plan.getEnabled()));
        config.put("intervalMinutes", interval > 0 ? interval : 5);
        return withPlans(config, plans);
    }

    private Map<String, Object> smartUpdateConfig(Long instanceId) {
        SmartUpdateSpec spec = smartUpdateService.getConfig(instanceId);
        OptionalInt local = versionService.getLocalVersion(instanceId);
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("enabled", Boolean.TRUE.equals(spec.getEnabled()));
        config.put("hour", spec.getHour());
        config.put("minute", spec.getMinute());
        config.put("lastCheckTime", spec.getLastCheckTime());
        config.put("lastLocalVersion", spec.getLastLocalVersion());
        config.put("lastServerVersion", spec.getLastServerVersion());
        config.put("lastCheckResult", spec.getLastCheckResult());
        config.put("localVersion", local.isPresent() ? local.getAsInt() : null);
        return withPlans(config,
                scheduleAdmin.listPlansForInstance(DstScheduleAdminService.TYPE_SMART_UPDATE, instanceId));
    }

    private Map<String, Object> withPlans(Map<String, Object> config, List<ScheduleVO> plans) {
        List<Map<String, Object>> planList = new ArrayList<>();
        for (ScheduleVO plan : plans) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("planId", plan.getId());
            p.put("name", plan.getName());
            p.put("cron", plan.getCron());
            p.put("enabled", plan.getEnabled());
            p.put("nextFireTime", plan.getNextFireTime());
            p.put("lastRunStatus", plan.getLastRunStatus());
            p.put("lastRunTime", plan.getLastRunTime());
            planList.add(p);
        }
        config.put("plans", planList);
        return config;
    }

    private static Boolean bool(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        return v != null && Boolean.parseBoolean(v.toString());
    }

    private static Integer intOf(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    private static long longOf(Object v, long def) {
        return v instanceof Number n ? n.longValue() : def;
    }

    private static String strOrNull(Object v) {
        return v == null ? null : v.toString();
    }
}
