package com.gameplatform.plugin.dst.service;

import com.gameplatform.common.result.PageResult;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.schedule.ScheduleCreateRequest;
import com.gameplatform.plugin.schedule.ScheduleQuery;
import com.gameplatform.plugin.schedule.ScheduleService;
import com.gameplatform.plugin.schedule.ScheduleUpdateRequest;
import com.gameplatform.plugin.schedule.ScheduleVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DST 定时计划统一管理层（ADR-0008）：本插件全部定时任务类型的平台计划
 * 创建/更新/删除/清理都经由此处，保证命名、payload 约定与"实例删除自清理"一致。
 *
 * <p>计划约定：
 * <ul>
 *   <li>handlerKey = {@code dst-<type>}（backup/restart/announce/startstop/
 *       autoReset/keepalive/smartUpdate）</li>
 *   <li>计划名 = {@code dst-<type>-<instanceId>[-<后缀>]}（announce 按序号、
 *       startstop 按 -start/-stop 后缀）</li>
 *   <li>payload 必含 {@code instanceId}；类型专属参数随 payload 传递
 *       （配置即计划——不在 ExtensionClient 另存配置副本）</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstScheduleAdminService {

    public static final String TYPE_BACKUP = "backup";
    public static final String TYPE_RESTART = "restart";
    public static final String TYPE_ANNOUNCE = "announce";
    public static final String TYPE_STARTSTOP = "startstop";
    public static final String TYPE_AUTO_RESET = "autoReset";
    public static final String TYPE_KEEPALIVE = "keepalive";
    public static final String TYPE_SMART_UPDATE = "smart-update";

    /** 本插件全部定时任务类型（实例删除清理时遍历） */
    public static final List<String> ALL_TYPES = List.of(
            TYPE_BACKUP, TYPE_RESTART, TYPE_ANNOUNCE, TYPE_STARTSTOP,
            TYPE_AUTO_RESET, TYPE_KEEPALIVE, TYPE_SMART_UPDATE);

    /** 间隔型 cron 解析（intervalCron 的逆操作） */
    private static final Pattern INTERVAL_CRON_RE = Pattern.compile("0 \\*/(\\d+) \\* \\* \\?");

    private final ScheduleService scheduleService;

    public static String handlerKeyOf(String type) {
        return "dst-" + type;
    }

    /** 列出本插件某 handlerKey 的全部计划 */
    public List<ScheduleVO> listPlans(String type) {
        PageResult<ScheduleVO> page = scheduleService.list(ScheduleQuery.builder()
                .handlerKey(handlerKeyOf(type)).page(1).size(100).build());
        return page == null || page.getRecords() == null ? List.of() : page.getRecords();
    }

    /** 列出某实例某类型的全部计划 */
    public List<ScheduleVO> listPlansForInstance(String type, Long instanceId) {
        return listPlans(type).stream()
                .filter(p -> instanceId.equals(payloadLong(p, "instanceId")))
                .toList();
    }

    /** 按计划名精确查找（本实例） */
    public ScheduleVO findPlanByName(String type, Long instanceId, String planName) {
        return listPlansForInstance(type, instanceId).stream()
                .filter(p -> planName.equals(p.getName()))
                .findFirst()
                .orElse(null);
    }

    /**
     * upsert 计划：同名则更新 cron/payload 并启用，否则创建。
     *
     * @return 计划 ID
     */
    public String upsertPlan(String type, String planName, Long instanceId,
                             String cron, Map<String, Object> payload) {
        ScheduleVO existing = findPlanByName(type, instanceId, planName);
        if (existing != null) {
            ScheduleUpdateRequest req = new ScheduleUpdateRequest();
            req.setCron(cron);
            req.setPayload(payload);
            scheduleService.update(existing.getId(), req);
            scheduleService.enable(existing.getId());
            return existing.getId();
        }
        return scheduleService.create(ScheduleCreateRequest.builder()
                .name(planName)
                .handlerKey(handlerKeyOf(type))
                .cron(cron)
                .payload(payload)
                .enabled(Boolean.TRUE)
                .build());
    }

    public void deletePlan(String planId) {
        scheduleService.delete(planId);
    }

    /** 删除某实例某类型的全部计划 */
    public void deletePlansForInstance(String type, Long instanceId) {
        for (ScheduleVO plan : listPlansForInstance(type, instanceId)) {
            try {
                scheduleService.delete(plan.getId());
                log.info("[DST] 已删除定时计划: {}", plan.getName());
            } catch (Exception e) {
                log.warn("[DST] 删除定时计划失败: {}, {}", plan.getName(), e.getMessage());
            }
        }
    }

    /** 实例删除后清理本插件全部类型的计划（触发时自清理机制调用） */
    public void cleanupAll(Long instanceId) {
        for (String type : ALL_TYPES) {
            deletePlansForInstance(type, instanceId);
        }
    }

    /** 每日 HH:mm → cron（6 位 Spring 语法） */
    public static String dailyCron(int minute, int hour) {
        return String.format("0 %d %d * * ?", minute, hour);
    }

    /** cron（每日型）→ {minute, hour}；非每日型返回 null */
    public static int[] parseDailyCron(String cron) {
        if (cron == null || !cron.matches("0 \\d+ \\d+ \\* \\* \\?")) {
            return null;
        }
        String[] parts = cron.split(" ");
        return new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }

    /** cron（间隔型，即 intervalCron 的产物）→ N；非间隔型返回 -1 */
    public static int parseIntervalCron(String cron) {
        if (cron == null) {
            return -1;
        }
        Matcher m = INTERVAL_CRON_RE.matcher(cron);
        return m.matches() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** 每 N 分钟 → cron（N 限 1-59，超范围抛业务异常） */
    public static String intervalCron(int intervalMinutes) {
        if (intervalMinutes < 1 || intervalMinutes > 59) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "间隔分钟数取值 1-59: " + intervalMinutes);
        }
        return String.format("0 */%d * * * ?", intervalMinutes);
    }

    /** "HH:mm" → 分钟校验拆分 */
    public static int[] parseTime(String time) {
        if (time == null || !time.matches("([01]\\d|2[0-3]):[0-5]\\d")) {
            throw new DstPluginException(DstPluginException.BUSINESS,
                    "时刻格式应为 HH:mm: " + time);
        }
        return new int[]{Integer.parseInt(time.substring(3)), Integer.parseInt(time.substring(0, 2))};
    }

    public static Long payloadLong(ScheduleVO plan, String key) {
        Object v = plan.getPayload() == null ? null : plan.getPayload().get(key);
        if (v == null) {
            return null;
        }
        try {
            return Long.parseLong(v.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ========== 类型化保存（控制器入口；配置即计划，无 ExtensionClient 副本） ==========

    /** 定时备份：{enabled, hour, minute, keepCount} */
    public void saveBackupPlan(Long instanceId, boolean enabled, Integer hour, Integer minute, Integer keepCount) {
        if (!enabled) {
            deletePlansForInstance(TYPE_BACKUP, instanceId);
            return;
        }
        requireHourMinute(hour, minute);
        int keep = keepCount == null || keepCount < 0 ? 10 : keepCount;
        upsertPlan(TYPE_BACKUP, planName(TYPE_BACKUP, instanceId), instanceId,
                dailyCron(minute, hour), Map.of("instanceId", instanceId, "keepCount", keep));
    }

    /** 定时重启：{enabled, hour, minute} */
    public void saveRestartPlan(Long instanceId, boolean enabled, Integer hour, Integer minute) {
        if (!enabled) {
            deletePlansForInstance(TYPE_RESTART, instanceId);
            return;
        }
        requireHourMinute(hour, minute);
        upsertPlan(TYPE_RESTART, planName(TYPE_RESTART, instanceId), instanceId,
                dailyCron(minute, hour), Map.of("instanceId", instanceId));
    }

    /** 定时公告：整体替换（items: [{content, intervalMinutes}]） */
    public void saveAnnouncePlans(Long instanceId, List<Map<String, Object>> items) {
        deletePlansForInstance(TYPE_ANNOUNCE, instanceId);
        if (items == null) {
            return;
        }
        int seq = 0;
        for (Map<String, Object> item : items) {
            String content = item.get("content") == null ? "" : item.get("content").toString().strip();
            int interval = item.get("intervalMinutes") instanceof Number n ? n.intValue() : 0;
            if (content.isEmpty() || interval <= 0) {
                continue;
            }
            seq++;
            upsertPlan(TYPE_ANNOUNCE, planName(TYPE_ANNOUNCE, instanceId) + "-" + seq, instanceId,
                    intervalCron(interval), Map.of("instanceId", instanceId, "content", content));
        }
    }

    /** 定时启停：{startTime: "HH:mm"|null, stopTime: "HH:mm"|null} */
    public void saveStartStopPlans(Long instanceId, String startTime, String stopTime) {
        String startPlan = planName(TYPE_STARTSTOP, instanceId) + "-start";
        String stopPlan = planName(TYPE_STARTSTOP, instanceId) + "-stop";
        if (startTime == null || startTime.isBlank()) {
            ScheduleVO plan = findPlanByName(TYPE_STARTSTOP, instanceId, startPlan);
            if (plan != null) {
                deletePlan(plan.getId());
            }
        } else {
            int[] hm = parseTime(startTime);
            upsertPlan(TYPE_STARTSTOP, startPlan, instanceId,
                    dailyCron(hm[0], hm[1]), Map.of("instanceId", instanceId, "action", "start"));
        }
        if (stopTime == null || stopTime.isBlank()) {
            ScheduleVO plan = findPlanByName(TYPE_STARTSTOP, instanceId, stopPlan);
            if (plan != null) {
                deletePlan(plan.getId());
            }
        } else {
            int[] hm = parseTime(stopTime);
            upsertPlan(TYPE_STARTSTOP, stopPlan, instanceId,
                    dailyCron(hm[0], hm[1]), Map.of("instanceId", instanceId, "action", "stop"));
        }
    }

    /** 自动重置：{enabled, time: "HH:mm", force, days} */
    public void saveAutoResetPlan(Long instanceId, boolean enabled, String time, boolean force, long days) {
        if (!enabled) {
            deletePlansForInstance(TYPE_AUTO_RESET, instanceId);
            return;
        }
        int[] hm = parseTime(time);
        upsertPlan(TYPE_AUTO_RESET, planName(TYPE_AUTO_RESET, instanceId), instanceId,
                dailyCron(hm[0], hm[1]),
                Map.of("instanceId", instanceId, "force", force, "days", Math.max(1, days)));
    }

    /** 保活：{enabled, intervalMinutes}（默认关闭，R8） */
    public void saveKeepalivePlan(Long instanceId, boolean enabled, Integer intervalMinutes) {
        if (!enabled) {
            deletePlansForInstance(TYPE_KEEPALIVE, instanceId);
            return;
        }
        int interval = intervalMinutes == null ? 5 : intervalMinutes;
        upsertPlan(TYPE_KEEPALIVE, planName(TYPE_KEEPALIVE, instanceId), instanceId,
                intervalCron(interval), Map.of("instanceId", instanceId));
    }

    private static String planName(String type, Long instanceId) {
        return "dst-" + type + "-" + instanceId;
    }

    private static void requireHourMinute(Integer hour, Integer minute) {
        if (hour == null || hour < 0 || hour > 23 || minute == null || minute < 0 || minute > 59) {
            throw new DstPluginException(DstPluginException.BUSINESS, "hour 取值 0-23，minute 取值 0-59");
        }
    }
}
