package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstSmartUpdateService;
import com.gameplatform.plugin.schedule.ScheduledTaskHandler;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 智能更新定时处理器（ADR-0007/0008）。
 *
 * <p>由平台 ScheduleService 每日触发（计划由 DstSmartUpdateService 按配置同步），
 * 也可通过计划手动触发（trigger）。执行逻辑：版本检查 → 无人判定 →
 * 更新并重启或转入无人等待。
 *
 * <p>自清理：payload 指向的实例已删除时（resolveEnv 抛"实例不存在"），
 * 删除自己的平台计划与配置，避免孤儿计划反复失败。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SmartUpdateScheduleHandler implements ScheduledTaskHandler {

    /** 快路径秒级返回；慢路径（无人在线直接更新）轮询 game-update 至多 20 分钟 */
    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L;

    private final DstSmartUpdateService smartUpdateService;

    @Override
    public String getKey() {
        return DstSmartUpdateService.HANDLER_KEY;
    }

    @Override
    public String getDisplayName() {
        return "DST 智能更新（无人在线时自动执行更新并重启）";
    }

    @Override
    public long getDefaultTimeoutMs() {
        return DEFAULT_TIMEOUT_MS;
    }

    @Override
    public TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        Long instanceId = payload.getLong("instanceId");
        if (instanceId == null) {
            throw new IllegalArgumentException("payload.instanceId 不能为空");
        }
        try {
            return smartUpdateService.checkAndMaybeUpdate(context, instanceId);
        } catch (DstPluginException e) {
            if (e.getMessage() != null
                    && e.getMessage().startsWith(DstInstanceSupport.INSTANCE_NOT_FOUND_PREFIX)) {
                log.info("[DST] 智能更新触发时发现实例已删除，执行自清理: instanceId={}", instanceId);
                smartUpdateService.cleanupInstance(instanceId);
                return TaskResult.failure("实例已删除，智能更新计划与配置已自动清理");
            }
            throw e;
        }
    }
}
