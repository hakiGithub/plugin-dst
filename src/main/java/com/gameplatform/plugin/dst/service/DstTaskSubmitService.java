package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskResult;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 一次性任务提交 + 轮询到终态的共享通道。
 *
 * <p>定时计划（ScheduledTaskHandler）内部需要复用任务中心能力
 * （互斥/日志/进度）时，经此提交既有 TaskHandler 任务并等待完成。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstTaskSubmitService {

    private final TaskService taskService;

    /**
     * 提交任务并轮询到终态。
     *
     * @param ctx           定时执行上下文；等待线程路径传 null（日志走 slf4j）
     * @param pollTimeoutMs 轮询上限
     * @param progressLabel 等待期间的进度文案
     */
    public TaskResult submitAndPoll(Long instanceId, String taskType, Map<String, Object> payload,
                                    @Nullable TaskContext ctx, long pollTimeoutMs,
                                    @Nullable String progressLabel) {
        log("提交任务 " + taskType + ": instanceId=" + instanceId, ctx);
        String taskId;
        try {
            taskId = taskService.submit(TaskSubmitRequest.builder()
                    .taskType(taskType)
                    .source("DST")
                    .scopeType("INSTANCE")
                    .scopeKey(String.valueOf(instanceId))
                    .payload(payload)
                    .build());
        } catch (Exception e) {
            return TaskResult.failure("提交任务 " + taskType + " 失败: " + e.getMessage());
        }

        long pollInterval = 15_000L;
        long deadline = System.currentTimeMillis() + pollTimeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (ctx != null && (ctx.isCancelled() || ctx.isTimeout())) {
                return TaskResult.failure("已取消或超时（任务 " + taskId + " 可能仍在执行）");
            }
            try {
                Thread.sleep(pollInterval);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return TaskResult.failure("等待任务完成时被中断");
            }
            TaskVO task = taskService.getTask(taskId);
            String status = task == null ? null : task.getStatus();
            if ("COMPLETED".equals(status)) {
                return TaskResult.success(Map.of("taskId", taskId),
                        task.getResultSummary() == null ? taskType + " 完成" : task.getResultSummary());
            }
            if ("FAILED".equals(status)) {
                return TaskResult.failure("任务失败: " + (task.getErrorMessage() == null
                        ? "未知原因" : task.getErrorMessage()));
            }
            if ("CANCELLED".equals(status)) {
                return TaskResult.failure("任务被取消");
            }
            if (ctx != null && progressLabel != null) {
                ctx.reportProgress(50, progressLabel);
            }
        }
        return TaskResult.failure("等待任务超时（任务 " + taskId + " 仍在执行，请到任务中心查看）");
    }

    private void log(String message, @Nullable TaskContext ctx) {
        if (ctx != null) {
            ctx.log(message);
        } else {
            log.info("[DST] {}", message);
        }
    }
}
