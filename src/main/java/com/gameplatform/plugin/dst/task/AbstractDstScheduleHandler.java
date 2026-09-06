package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.schedule.ScheduledTaskHandler;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;

/**
 * DST 定时处理器公共基座：统一的"实例已删除自清理"模板与可中断睡眠。
 *
 * <p>平台契约要求 Handler 无状态——本基座只持有无状态的协作服务。
 * payload 指向的实例不存在时（触发时实例已被删除），删除该实例在本插件
 * 全部类型的定时计划（PluginContext 不暴露子容器，PF4J 扩展类无法注入 Bean，
 * 故采用触发时惰性自清理；与 ADR-0008 后果条款的偏差已补记于该 ADR）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public abstract class AbstractDstScheduleHandler implements ScheduledTaskHandler {

    protected final DstScheduleAdminService scheduleAdmin;
    protected final DstPlayerSamplingEngine samplingEngine;

    protected AbstractDstScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                         DstPlayerSamplingEngine samplingEngine) {
        this.scheduleAdmin = scheduleAdmin;
        this.samplingEngine = samplingEngine;
    }

    @Override
    public final TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        Long instanceId = payload.getLong("instanceId");
        try {
            return doExecute(context, payload, instanceId);
        } catch (DstPluginException e) {
            if (instanceId != null && e.getMessage() != null
                    && e.getMessage().startsWith(DstInstanceSupport.INSTANCE_NOT_FOUND_PREFIX)) {
                scheduleAdmin.cleanupAll(instanceId);
                samplingEngine.cleanupInstance(instanceId);
                return TaskResult.failure("实例已删除，相关定时计划与采样数据已自动清理");
            }
            throw e;
        }
    }

    protected abstract TaskResult doExecute(TaskContext context, TaskPayload payload,
                                            Long instanceId) throws Exception;

    /**
     * 可中断睡眠（1 秒粒度），响应取消/超时。
     *
     * @return false 表示已取消或超时，调用方应尽快退出
     */
    protected boolean sleepInterruptible(TaskContext context, long totalMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + totalMs;
        while (System.currentTimeMillis() < deadline) {
            if (context.isCancelled() || context.isTimeout()) {
                return false;
            }
            Thread.sleep(Math.min(1000, deadline - System.currentTimeMillis()));
        }
        return !context.isCancelled() && !context.isTimeout();
    }
}
