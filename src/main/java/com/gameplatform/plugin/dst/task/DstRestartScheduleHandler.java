package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 定时重启处理器（直译 DMP scheduler/room.go:35-53）。
 *
 * <p>先以中英文系统消息播报"1 分钟后重启"，60 秒后重启实例。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstRestartScheduleHandler extends AbstractDstScheduleHandler {

    private final DstConsoleService consoleService;
    private final InstanceQueryService instanceQueryService;

    public DstRestartScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                     DstPlayerSamplingEngine samplingEngine,
                                       DstConsoleService consoleService,
                                     InstanceQueryService instanceQueryService) {
        super(scheduleAdmin, samplingEngine);
        this.consoleService = consoleService;
        this.instanceQueryService = instanceQueryService;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_RESTART);
    }

    @Override
    public String getDisplayName() {
        return "DST 定时重启";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) throws Exception {
        context.log("定时重启触发，提前播报");
        // 播报文案照抄 DMP scheduler/room.go:38-39
        consoleService.sendCommand(instanceId, "TheNet:SystemMessage("
                + DstConsoleService.luaQuote("自动重启任务触发：将在1分钟后重启服务器，在线玩家请在5分钟后重连") + ")");
        consoleService.sendCommand(instanceId, "TheNet:SystemMessage("
                + DstConsoleService.luaQuote("Automatic restart task triggered: The server will restart in 1 minute. "
                + "Online players, please reconnect after 5 minutes") + ")");

        if (!sleepInterruptible(context, 60_000L)) {
            return TaskResult.failure("已取消或超时（未执行重启）");
        }
        boolean ok = instanceQueryService.restartInstance(instanceId);
        return ok ? TaskResult.success(Map.of(), "定时重启完成")
                : TaskResult.failure("定时重启失败（restartInstance 返回 false）");
    }
}
