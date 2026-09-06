package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.service.DstBackupService;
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
 * 备份/恢复任务。
 *
 * <p>payload 参数：
 * <ul>
 *   <li>{@code instanceId}：实例 ID（必填）</li>
 *   <li>{@code action}：backup / restore（必填）</li>
 *   <li>{@code backupName}：restore 时的备份文件名（restore 必填）</li>
 *   <li>{@code keepCount}：备份完成后保留份数，超出删除最旧（可选）</li>
 * </ul>
 *
 * <p>恢复要求服务器已停止（解包会覆盖集群目录，运行中恢复会损坏存档）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackupTaskHandler implements TaskHandler {

    private static final long DEFAULT_TIMEOUT_MS = 10 * 60 * 1000L;

    private final DstBackupService backupService;
    private final DstInstanceSupport instanceSupport;
    private final FileAccessService fileAccessService;

    @Override
    public String getType() {
        return "backup";
    }

    @Override
    public String getDisplayName() {
        return "DST 备份/恢复";
    }

    @Override
    public boolean isRetryable() {
        return false;
    }

    @Override
    public int getMaxRetryCount() {
        return 0;
    }

    @Override
    public long getDefaultTimeoutMs() {
        return DEFAULT_TIMEOUT_MS;
    }

    @Override
    public void onSubmit(TaskSubmitContext ctx) {
        Long instanceId = ctx.getPayload().getLong("instanceId");
        String action = ctx.getPayload().getString("action");
        if (instanceId == null) {
            throw new IllegalArgumentException("instanceId 不能为空");
        }
        if (!"backup".equals(action) && !"restore".equals(action)) {
            throw new IllegalArgumentException("action 仅支持 backup / restore");
        }
        if ("restore".equals(action) && ctx.getPayload().getString("backupName") == null) {
            throw new IllegalArgumentException("restore 需要 backupName");
        }
    }

    @Override
    public TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        Long instanceId = payload.getLong("instanceId");
        String action = payload.getString("action");
        DstEnv env = instanceSupport.resolveEnv(instanceId);

        if (context.isCancelled() || context.isTimeout()) {
            return TaskResult.failure("任务已取消或超时");
        }

        String command;
        if ("backup".equals(action)) {
            command = backupService.buildBackupCommand(env);
            context.log("执行集群备份: " + env.clusterName());
        } else {
            // 恢复前自动安全备份（对 DMP 的改进：DMP 恢复无保护，覆盖是破坏性的）
            if (!Boolean.parseBoolean(payload.getString("guardBackup", "true"))) {
                context.log("按配置跳过恢复前安全备份");
            } else {
                String guardCommand = backupService.buildBackupCommand(env, "dst-guard-");
                context.log("恢复前自动安全备份...");
                FileAccessService.CommandResult guardResult =
                        fileAccessService.executeCommand(env.hostId(), guardCommand, DEFAULT_TIMEOUT_MS - 5_000);
                if (!guardResult.isSuccess()) {
                    return TaskResult.failure("恢复前安全备份失败，已中止恢复: "
                            + (guardResult.getError() != null && !guardResult.getError().isBlank()
                            ? guardResult.getError() : guardResult.getOutput()));
                }
                context.log("安全备份完成，开始恢复");
            }
            command = backupService.buildRestoreCommand(env, payload.getString("backupName"));
            context.log("从备份恢复: " + payload.getString("backupName") + "（要求服务器已停止）");
        }
        context.reportProgress(30, action.equals("backup") ? "tar 打包中..." : "解包恢复中...");

        FileAccessService.CommandResult result =
                fileAccessService.executeCommand(env.hostId(), command, DEFAULT_TIMEOUT_MS - 5_000);
        if (!result.isSuccess()) {
            return TaskResult.failure((result.getError() != null && !result.getError().isBlank()
                    ? result.getError() : result.getOutput()) + " (exit=" + result.getExitCode() + ")");
        }

        context.reportProgress(90, "完成");
        if ("backup".equals(action)) {
            Integer keepCount = payload.getInteger("keepCount");
            if (keepCount != null && keepCount > 0) {
                trimBackups(context, instanceId, keepCount);
            }
        }
        Map<String, Object> data = Map.of("action", action);
        return TaskResult.success(data, ("backup".equals(action) ? "备份完成" : "恢复完成"));
    }

    private void trimBackups(TaskContext context, Long instanceId, int keepCount) {
        try {
            var backups = backupService.listBackups(instanceId);
            int removed = 0;
            for (int i = keepCount; i < backups.size(); i++) {
                backupService.deleteBackup(instanceId, backups.get(i).name());
                removed++;
            }
            if (removed > 0) {
                context.log("按保留份数 " + keepCount + " 清理了 " + removed + " 个旧备份");
            }
        } catch (Exception e) {
            context.log("WARN: 清理旧备份失败: " + e.getMessage());
        }
    }

    @Override
    public String getResultSummary(TaskResult result) {
        return result.isSuccess() ? result.getMessage() : result.getMessage();
    }

    @Override
    public String getMutexKey(TaskPayload payload) {
        Long instanceId = payload.getLong("instanceId");
        return instanceId == null ? "" : "dst-backup-" + instanceId;
    }
}
