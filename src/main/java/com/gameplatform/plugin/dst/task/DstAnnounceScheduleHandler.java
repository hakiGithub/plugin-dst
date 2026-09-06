package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 定时公告处理器（直译 DMP scheduler/room.go:146-151）。
 *
 * <p>每条公告一个计划，按 payload.content 周期注入 c_announce；
 * 内容剥除单双引号防控制台注入（DMP 同款清洗）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstAnnounceScheduleHandler extends AbstractDstScheduleHandler {

    private final DstConsoleService consoleService;

    public DstAnnounceScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                      DstPlayerSamplingEngine samplingEngine,
                                       DstConsoleService consoleService) {
        super(scheduleAdmin, samplingEngine);
        this.consoleService = consoleService;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_ANNOUNCE);
    }

    @Override
    public String getDisplayName() {
        return "DST 定时公告";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) {
        String content = payload.getString("content");
        if (content == null || content.isBlank()) {
            return TaskResult.failure("公告内容为空");
        }
        String cleaned = content.replace("'", "").replace("\"", "");
        consoleService.sendCommand(instanceId, "c_announce(" + DstConsoleService.luaQuote(cleaned) + ")");
        return TaskResult.success(Map.of(), "公告已发送: " + cleaned);
    }
}
