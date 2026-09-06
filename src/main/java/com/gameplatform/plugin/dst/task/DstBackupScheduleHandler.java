package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.dst.service.DstTaskSubmitService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 定时备份处理器（ADR-0008：自管调度迁移至平台 ScheduleService）。
 *
 * <p>payload：{@code instanceId}、{@code keepCount}（保留份数，0 不清理）。
 * 内部提交既有 backup 一次性任务（保留任务中心的互斥/日志/超时能力）并轮询完成。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstBackupScheduleHandler extends AbstractDstScheduleHandler {

    private static final long POLL_TIMEOUT_MS = 11 * 60 * 1000L; // backup 任务超时 10 分钟 + 余量

    private final DstTaskSubmitService taskSubmitService;

    public DstBackupScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                    DstPlayerSamplingEngine samplingEngine,
                                       DstTaskSubmitService taskSubmitService) {
        super(scheduleAdmin, samplingEngine);
        this.taskSubmitService = taskSubmitService;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_BACKUP);
    }

    @Override
    public String getDisplayName() {
        return "DST 定时备份";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) {
        Integer keepCount = payload.getInteger("keepCount");
        Map<String, Object> taskPayload = new LinkedHashMap<>();
        taskPayload.put("instanceId", instanceId);
        taskPayload.put("action", "backup");
        if (keepCount != null && keepCount > 0) {
            taskPayload.put("keepCount", keepCount);
        }
        context.log("定时备份触发（keepCount=" + keepCount + "）");
        return taskSubmitService.submitAndPoll(instanceId, "backup", taskPayload,
                context, POLL_TIMEOUT_MS, "等待备份任务完成...");
    }
}
