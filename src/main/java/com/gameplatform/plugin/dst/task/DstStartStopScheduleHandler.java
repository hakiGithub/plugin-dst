package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstConsoleService;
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
 * 定时启停处理器（直译 DMP scheduler/room.go:87-108）。
 *
 * <p>每个实例两个计划（payload.action = start / stop）：start 直接启动；
 * stop 先播报"1 分钟后关闭"，60 秒后停止实例。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstStartStopScheduleHandler extends AbstractDstScheduleHandler {

    private final DstConsoleService consoleService;
    private final InstanceQueryService instanceQueryService;

    public DstStartStopScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                       DstPlayerSamplingEngine samplingEngine,
                                       DstConsoleService consoleService,
                                       InstanceQueryService instanceQueryService) {
        super(scheduleAdmin, samplingEngine);
        this.consoleService = consoleService;
        this.instanceQueryService = instanceQueryService;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_STARTSTOP);
    }

    @Override
    public String getDisplayName() {
        return "DST 定时启停";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) throws Exception {
        String action = payload.getString("action", "start");
        if ("start".equals(action)) {
            boolean ok = instanceQueryService.startInstance(instanceId);
            return ok ? TaskResult.success(Map.of(), "定时启动完成")
                    : TaskResult.failure("定时启动失败（实例可能已在运行）");
        }
        if (!"stop".equals(action)) {
            return TaskResult.failure("未知 action: " + action);
        }
        context.log("定时停止触发，提前播报");
        // 播报文案照抄 DMP scheduler/room.go:99-100（其英文行误写 restart，为对齐保留）
        consoleService.sendCommand(instanceId, "TheNet:SystemMessage("
                + DstConsoleService.luaQuote("自动关机任务触发：将在1分钟后关闭服务器") + ")");
        consoleService.sendCommand(instanceId, "TheNet:SystemMessage("
                + DstConsoleService.luaQuote("Automatic shutdown task triggered: The server will restart in 1 minute") + ")");
        if (!sleepInterruptible(context, 60_000L)) {
            return TaskResult.failure("已取消或超时（未执行停止）");
        }
        boolean ok = instanceQueryService.stopInstance(instanceId);
        return ok ? TaskResult.success(Map.of(), "定时停止完成")
                : TaskResult.failure("定时停止失败（stopInstance 返回 false）");
    }
}
