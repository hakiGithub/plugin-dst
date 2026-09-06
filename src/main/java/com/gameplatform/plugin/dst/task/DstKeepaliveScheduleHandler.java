package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstKeepaliveService;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 自动保活处理器（双信号假死判定，R8；默认关闭——需在定时任务页显式启用）。
 *
 * <p>payload：{@code instanceId}。判定与拉起逻辑在 DstKeepaliveService
 * （Handler 无状态契约，心跳状态收敛在服务侧）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstKeepaliveScheduleHandler extends AbstractDstScheduleHandler {

    private final DstKeepaliveService keepaliveService;

    public DstKeepaliveScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                       DstPlayerSamplingEngine samplingEngine,
                                       DstKeepaliveService keepaliveService) {
        super(scheduleAdmin, samplingEngine);
        this.keepaliveService = keepaliveService;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_KEEPALIVE);
    }

    @Override
    public String getDisplayName() {
        return "DST 自动保活（假死重启）";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) {
        context.log("保活检查（双信号：tmux 进程 + 日志心跳）");
        return keepaliveService.check(instanceId);
    }
}
