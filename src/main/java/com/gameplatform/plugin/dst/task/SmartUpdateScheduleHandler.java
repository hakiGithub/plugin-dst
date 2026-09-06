package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.dst.service.DstSmartUpdateService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 智能更新定时处理器（ADR-0007/0008）。
 *
 * <p>由平台 ScheduleService 每日触发（计划由 DstSmartUpdateService 按配置同步），
 * 也可通过计划手动触发（trigger）。执行逻辑：版本检查 → 无人判定 →
 * 更新并重启或转入无人等待。实例已删除的自清理由基座统一处理。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class SmartUpdateScheduleHandler extends AbstractDstScheduleHandler {

    /** 快路径秒级返回；慢路径（无人在线直接更新）轮询 game-update 至多 20 分钟 */
    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L;

    private final DstSmartUpdateService smartUpdateService;

    public SmartUpdateScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                      DstPlayerSamplingEngine samplingEngine,
                                       DstSmartUpdateService smartUpdateService) {
        super(scheduleAdmin, samplingEngine);
        this.smartUpdateService = smartUpdateService;
    }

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
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) throws Exception {
        if (instanceId == null) {
            throw new IllegalArgumentException("payload.instanceId 不能为空");
        }
        return smartUpdateService.checkAndMaybeUpdate(context, instanceId);
    }
}
