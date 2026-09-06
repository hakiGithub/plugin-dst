package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.dst.service.DstIdleTracker;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstScheduleAdminService;
import com.gameplatform.plugin.service.InstanceFileService;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 自动重置世界处理器（直译 DMP scheduler/room.go:55-85 + dst/room.go:142-177）。
 *
 * <p>payload：{@code instanceId}、{@code force}（true=无视空闲条件）、
 * {@code days}（force=false 时要求无人满 N 天，数据源 DstIdleTracker——
 * 玩家域采样落地前恒为 0，idle 模式天然不触发）。
 *
 * <p>两模式都先注入 {@code c_regenerateworld()}（游戏内重生成，不删档）；
 * 注入失败且 force=true 时降级强制重置：停服 → 删各分片 save 目录
 * （保留 leveldataoverride/modoverrides/server.ini）→ 启动。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstAutoResetScheduleHandler extends AbstractDstScheduleHandler {

    private final DstConsoleService consoleService;
    private final DstInstanceSupport instanceSupport;
    private final InstanceQueryService instanceQueryService;
    private final InstanceFileService instanceFileService;
    private final DstIdleTracker idleTracker;

    public DstAutoResetScheduleHandler(DstScheduleAdminService scheduleAdmin,
                                       DstPlayerSamplingEngine samplingEngine,
                                       DstConsoleService consoleService,
                                       DstInstanceSupport instanceSupport,
                                       InstanceQueryService instanceQueryService,
                                       InstanceFileService instanceFileService,
                                       DstIdleTracker idleTracker) {
        super(scheduleAdmin, samplingEngine);
        this.consoleService = consoleService;
        this.instanceSupport = instanceSupport;
        this.instanceQueryService = instanceQueryService;
        this.instanceFileService = instanceFileService;
        this.idleTracker = idleTracker;
    }

    @Override
    public String getKey() {
        return DstScheduleAdminService.handlerKeyOf(DstScheduleAdminService.TYPE_AUTO_RESET);
    }

    @Override
    public String getDisplayName() {
        return "DST 自动重置世界";
    }

    @Override
    protected TaskResult doExecute(TaskContext context, TaskPayload payload, Long instanceId) {
        boolean force = Boolean.parseBoolean(payload.getString("force", "false"));
        long days = parseDays(payload.getString("days", "3"));

        if (!force) {
            long idle = idleTracker.getIdleSeconds(instanceId);
            long required = days * 86400L;
            if (idle < required) {
                return TaskResult.success(Map.of("idleSeconds", idle, "requiredSeconds", required),
                        "未达空闲阈值（已闲置 " + idle + "s / 要求 " + required + "s），跳过重置");
            }
        }

        context.log("注入 c_regenerateworld()（游戏内重生成世界）");
        try {
            consoleService.sendCommand(instanceId, "c_regenerateworld()");
        } catch (Exception e) {
            if (!force) {
                return TaskResult.failure("注入重生成命令失败: " + e.getMessage());
            }
            context.log("注入失败，force 模式降级强制重置（删 save 后重启）");
            return hardReset(context, instanceId, e.getMessage());
        }
        idleTracker.reset(instanceId);
        return TaskResult.success(Map.of(), "已注入 c_regenerateworld()，世界将在游戏内重新生成");
    }

    /** 强制重置：停服 → 删各分片 save 目录（保留世界配置）→ 启动（DMP game.Reset(true) 等价） */
    private TaskResult hardReset(TaskContext context, Long instanceId, String reason) {
        try {
            var env = instanceSupport.resolveEnv(instanceId);
            context.log("强制重置：停止实例");
            instanceQueryService.stopInstance(instanceId);
            for (String shardDir : new String[]{DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES}) {
                String saveDir = DstConstants.clusterDir(env.clusterName()) + "/" + shardDir + "/save";
                context.log("删除 " + saveDir);
                try {
                    instanceFileService.deleteDirectory(instanceId, saveDir, true);
                } catch (Exception e) {
                    context.log("WARN: 删除失败（可能不存在）: " + e.getMessage());
                }
            }
            instanceQueryService.startInstance(instanceId);
            idleTracker.reset(instanceId);
            return TaskResult.success(Map.of(), "强制重置完成（原注入失败: " + reason + "）");
        } catch (Exception e) {
            return TaskResult.failure("强制重置失败: " + e.getMessage());
        }
    }

    private static long parseDays(String days) {
        try {
            return Math.max(1, Long.parseLong(days.strip()));
        } catch (Exception e) {
            return 3;
        }
    }
}
