package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.FileAccessService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskHandler;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import com.gameplatform.plugin.task.TaskSubmitContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 游戏更新任务：容器内执行 LinuxGSM 标准更新命令（含文件校验）。
 *
 * <p>不走 InstanceQueryService.executeCommand（适配器内嵌 60s 超时，更新会超时），
 * 而是用与 LinuxGsmDockerAdapter 相同的命令形态自带长超时执行：
 * {@code docker exec --user linuxgsm -w /app <容器> ./dstserver update}。
 *
 * <p>payload：{@code instanceId}（必填）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GameUpdateTaskHandler implements TaskHandler {

    /** steamcmd 更新 + 校验通常 1~5 分钟，留足余量 */
    private static final long DEFAULT_TIMEOUT_MS = 15 * 60 * 1000L;

    private final DstInstanceSupport instanceSupport;
    private final FileAccessService fileAccessService;

    @Override
    public String getType() {
        return "game-update";
    }

    @Override
    public String getDisplayName() {
        return "DST 游戏更新";
    }

    @Override
    public boolean isRetryable() {
        return true;
    }

    @Override
    public int getMaxRetryCount() {
        return 1;
    }

    @Override
    public long getDefaultTimeoutMs() {
        return DEFAULT_TIMEOUT_MS;
    }

    @Override
    public void onSubmit(TaskSubmitContext ctx) {
        if (ctx.getPayload().getLong("instanceId") == null) {
            throw new IllegalArgumentException("instanceId 不能为空");
        }
    }

    @Override
    public TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        DstEnv env = instanceSupport.resolveEnv(payload.getLong("instanceId"));

        if (context.isCancelled() || context.isTimeout()) {
            return TaskResult.failure("任务已取消或超时");
        }

        String command = String.format(
                "timeout %d docker exec --user linuxgsm -w /app %s ./dstserver update",
                DEFAULT_TIMEOUT_MS / 1000 - 30, env.containerName());
        context.log("执行游戏更新（steamcmd 更新 + 校验）: " + env.containerName());
        context.reportProgress(20, "steamcmd 更新中（通常 1~5 分钟）...");

        FileAccessService.CommandResult result =
                fileAccessService.executeCommand(env.hostId(), command, DEFAULT_TIMEOUT_MS - 10_000);
        if (!result.isSuccess()) {
            String detail = result.getError() != null && !result.getError().isBlank()
                    ? result.getError() : result.getOutput();
            return TaskResult.failure("更新失败 (exit=" + result.getExitCode() + "): " + tail(detail, 400));
        }
        context.reportProgress(100, "更新完成");
        context.log("更新输出尾部:\n" + tail(result.getOutput(), 600));
        return TaskResult.success(Map.of(), "游戏更新完成");
    }

    @Override
    public String getResultSummary(TaskResult result) {
        return result.getMessage();
    }

    @Override
    public String getMutexKey(TaskPayload payload) {
        // 更新与备份互斥（都大量读写游戏目录）
        Long instanceId = payload.getLong("instanceId");
        return instanceId == null ? "" : "dst-backup-" + instanceId;
    }

    private static String tail(String s, int max) {
        if (s == null) {
            return "";
        }
        s = s.strip();
        return s.length() <= max ? s : "..." + s.substring(s.length() - max);
    }
}
