package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.dto.ModDTOs;
import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.dst.service.DstWorkshopService;
import com.gameplatform.plugin.dst.util.AcfParser;
import com.gameplatform.plugin.service.FileAccessService;
import com.gameplatform.plugin.service.InstanceFileService;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskHandler;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import com.gameplatform.plugin.task.TaskSubmitContext;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 工坊 mod 下载任务（DMP dst/mod.go downloadMod 直译，路径适配 LGSM 容器）。
 *
 * <p>流程：steamcmd 下载到插件临时目录（容器 /data/dst_plugin/ugc_tmp/&lt;cluster&gt;）
 * → 复制 content 到各分片 UGC 目录（serverfiles/ugc_mods/&lt;cluster&gt;/&lt;shard&gt;/content/322330/&lt;id&gt;）
 * → Java 侧合并 appworkshop_322330.acf → 清理临时目录。
 * acf 手术与 ugc_mods 目录布局为 R6 实测项。
 *
 * <p>payload：{@code instanceId}（必填）、{@code modId}（必填，纯数字）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ModDownloadTaskHandler implements TaskHandler {

    /** steamcmd 下载通常 10 秒 ~ 10 分钟（视 mod 大小） */
    private static final long DEFAULT_TIMEOUT_MS = 15 * 60 * 1000L;
    private static final long PROGRESS_POLL_INTERVAL_MS = 2_000L;
    /** 容器内 steamcmd 候选（LGSM 镜像自带 steamcmd 的位置，R6 实测项；可经 dst.steamcmdPath 覆盖） */
    private static final List<String> STEAMCMD_CANDIDATES = List.of("./steamcmd/steamcmd.sh", "steamcmd");

    private final DstInstanceSupport instanceSupport;
    private final FileAccessService fileAccessService;
    private final InstanceFileService instanceFileService;
    private final DstWorkshopService workshopService;

    /** steamcmd 阻塞执行专用线程（避免裸线程在插件卸载时泄漏） */
    private final ExecutorService steamcmdExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dst-mod-download-steamcmd");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    public void shutdown() {
        steamcmdExecutor.shutdownNow();
    }

    @Override
    public String getType() {
        return "mod-download";
    }

    @Override
    public String getDisplayName() {
        return "DST 工坊 Mod 下载";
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
        String modId = ctx.getPayload().getString("modId");
        if (instanceId == null) {
            throw new IllegalArgumentException("instanceId 不能为空");
        }
        if (modId == null || !modId.strip().matches("\\d+")) {
            throw new IllegalArgumentException("modId 必须为纯数字工坊 ID");
        }
    }

    @Override
    public String getMutexKey(TaskPayload payload) {
        // 同实例串行下载（acf 合并非并发安全），不同实例可并行
        Long instanceId = payload.getLong("instanceId");
        return instanceId == null ? "" : "dst-mod-download-" + instanceId;
    }

    @Override
    public TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        Long instanceId = payload.getLong("instanceId");
        String modId = payload.getString("modId").strip();
        DstEnv env = instanceSupport.resolveEnv(instanceId);

        // 0. Steam 侧体积（进度基准；查询失败不阻塞，仅进度不可知）
        Long totalSize = null;
        for (ModDTOs.WorkshopItemDTO item : workshopService.fetchDetails(List.of(modId))) {
            if (modId.equals(item.getId())) {
                totalSize = item.getFileSize();
            }
        }
        context.reportProgress(5, "开始下载 mod " + modId
                + (totalSize == null ? "" : "（约 " + (totalSize / 1024 / 1024) + " MB）"));

        String tmpRel = DstConstants.ugcTmpRoot(env.clusterName());
        String tmpAbs = DstConstants.containerPath(tmpRel);

        // 1. steamcmd 下载（阻塞调用放专用线程，主循环轮询目录大小报进度）
        exec(env, "rm -rf " + quote(tmpAbs));
        boolean downloaded = false;
        String lastError = "";
        for (String steamcmd : steamcmdCandidates(env)) {
            String cmd = String.format(
                    "docker exec --user linuxgsm -w /app %s %s +force_install_dir %s +login anonymous "
                            + "+workshop_download_item %s %s +quit",
                    quote(env.containerName()), quote(steamcmd), quote(tmpAbs),
                    DstConstants.WORKSHOP_APP_ID, modId);
            String contentRel = tmpRel + "/steamapps/workshop/content/" + DstConstants.WORKSHOP_APP_ID + "/" + modId;
            DownloadOutcome outcome = runSteamcmd(context, env, cmd, contentRel, totalSize);
            if (outcome.success()) {
                downloaded = true;
                break;
            }
            lastError = outcome.message();
            context.log("steamcmd 候选路径失败（" + steamcmd + "）: " + outcome.message());
        }
        if (!downloaded) {
            cleanup(env, tmpRel);
            return TaskResult.failure("steamcmd 下载失败（所有候选路径均失败）: " + lastError);
        }
        context.reportProgress(70, "下载完成，复制到各分片 UGC 目录...");

        // 2. 复制 content 到各分片 UGC 目录（先删旧目录再拷，对齐 DMP removeGameOldMod——
        //    否则重下载时新旧文件合并污染 content）
        String srcContent = tmpAbs + "/steamapps/workshop/content/" + DstConstants.WORKSHOP_APP_ID + "/" + modId;
        for (String shardDir : List.of(DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES)) {
            String dstContentDir = DstConstants.containerPath(
                    DstConstants.ugcContentDir(env.clusterName(), shardDir));
            String modDir = DstConstants.containerPath(
                    DstConstants.ugcModDir(env.clusterName(), shardDir, modId));
            String copyCmd = "mkdir -p " + quote(dstContentDir)
                    + " && rm -rf " + quote(modDir)
                    + " && cp -r " + quote(srcContent) + " " + quote(dstContentDir) + "/";
            var copyResult = exec(env, copyCmd);
            if (!copyResult.isSuccess()) {
                cleanup(env, tmpRel);
                return TaskResult.failure("复制 mod 到分片 " + shardDir + " 失败: " + safeErr(copyResult));
            }
        }

        // 3. acf 合并（Java 侧；读 Master 分片 acf 合并后写全部分片，对齐 DMP processAcf）
        try {
            mergeAcf(env, tmpRel, modId);
        } catch (Exception e) {
            // acf 失败恢复下载前状态（acf 与已复制内容清理）
            cleanup(env, tmpRel);
            for (String shardDir : List.of(DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES)) {
                exec(env, "rm -rf " + quote(DstConstants.containerPath(
                        DstConstants.ugcModDir(env.clusterName(), shardDir, modId))));
            }
            return TaskResult.failure("acf 合并失败（已回滚复制内容）: " + e.getMessage());
        }
        context.reportProgress(95, "acf 已合并，清理临时目录...");

        // 4. 清理临时目录
        cleanup(env, tmpRel);
        context.reportProgress(100, "mod " + modId + " 下载完成");
        return TaskResult.success(Map.of("modId", modId), "mod " + modId + " 下载完成，配置后重启分片生效");
    }

    // ========== 内部步骤 ==========

    private record DownloadOutcome(boolean success, String message) {
    }

    /**
     * 执行 steamcmd（阻塞调用放专用线程池），主循环轮询 downloads/temp 目录字节数报进度。
     * 取消语义：协作式——置取消标志后停止报进度并返回失败，已启动的 steamcmd 自然跑完
     * （docker exec 无法安全中断，残留临时目录由下次下载前的 rm -rf 清理）。
     */
    private DownloadOutcome runSteamcmd(TaskContext context, DstEnv env, String cmd,
                                        String contentRel, Long totalSize) throws InterruptedException {
        AtomicReference<FileAccessService.CommandResult> resultRef = new AtomicReference<>();
        Future<?> worker = steamcmdExecutor.submit(() ->
                resultRef.set(fileAccessService.executeCommand(env.hostId(), cmd, DEFAULT_TIMEOUT_MS - 30_000)));

        String downloadsAbs = DstConstants.containerPath(
                tmpRootOf(contentRel) + "/steamapps/workshop/downloads/" + DstConstants.WORKSHOP_APP_ID);
        String tempAbs = DstConstants.containerPath(
                tmpRootOf(contentRel) + "/steamapps/workshop/temp/" + DstConstants.WORKSHOP_APP_ID);

        try {
            while (!worker.isDone()) {
                if (context.isCancelled() || context.isTimeout()) {
                    return new DownloadOutcome(false, "任务已取消或超时（steamcmd 仍在容器内执行，稍后自动结束）");
                }
                Thread.sleep(PROGRESS_POLL_INTERVAL_MS);
                if (worker.isDone()) {
                    break;
                }
                if (totalSize != null && totalSize > 0) {
                    long current = dirBytes(env, quote(downloadsAbs) + " " + quote(tempAbs));
                    int pct = 10 + (int) Math.min(60, 60.0 * current / totalSize);
                    context.reportProgress(pct, "steamcmd 下载中（"
                            + current / 1024 / 1024 + "/" + totalSize / 1024 / 1024 + " MB）...");
                }
            }
        } finally {
            worker.cancel(true);
        }
        FileAccessService.CommandResult result = resultRef.get();
        if (result == null || !result.isSuccess()) {
            return new DownloadOutcome(false, result == null ? "无结果"
                    : "exit=" + result.getExitCode() + " " + safeErr(result));
        }
        // 下载成功判据：content/<modId> 目录存在
        String check = "test -d " + quote(DstConstants.containerPath(contentRel)) + " && echo OK";
        FileAccessService.CommandResult checkResult = exec(env, check);
        if (!checkResult.isSuccess() || !checkResult.getOutput().contains("OK")) {
            return new DownloadOutcome(false, "steamcmd 退出成功但未找到下载内容（id 错误或创意工坊不可用）");
        }
        return new DownloadOutcome(true, "ok");
    }

    private void mergeAcf(DstEnv env, String tmpRel, String modId) {
        String srcAcfRel = tmpRel + "/steamapps/appworkshop_" + DstConstants.WORKSHOP_APP_ID + ".acf";
        if (!instanceFileService.exists(env.instanceId(), srcAcfRel)) {
            throw new IllegalStateException("steamcmd 未生成 appworkshop acf: " + srcAcfRel);
        }
        String srcAcf = instanceFileService.readTextFile(env.instanceId(), srcAcfRel);
        AcfParser.Node modNode = AcfParser.parse(srcAcf).getWorkshopItemsInstalled(modId);

        String masterAcfRel = DstConstants.ugcAcf(env.clusterName(), DstConstants.SHARD_MASTER);
        List<String> merged;
        if (instanceFileService.exists(env.instanceId(), masterAcfRel)) {
            String existing = instanceFileService.readTextFile(env.instanceId(), masterAcfRel);
            if (existing == null || existing.isBlank()) {
                merged = AcfParser.parse(srcAcf).format();
            } else {
                AcfParser gameAcf = AcfParser.parse(existing);
                gameAcf.addWorkshopItemsInstalled(modNode);
                merged = gameAcf.format();
            }
        } else {
            merged = AcfParser.parse(srcAcf).format();
        }
        String content = String.join("\n", merged) + "\n";
        for (String shardDir : List.of(DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES)) {
            instanceFileService.writeTextFile(env.instanceId(),
                    DstConstants.ugcAcf(env.clusterName(), shardDir), content);
        }
    }

    private List<String> steamcmdCandidates(DstEnv env) {
        List<String> candidates = new ArrayList<>(STEAMCMD_CANDIDATES);
        try {
            var vo = instanceSupport.getInstance(env.instanceId());
            String override = instanceSupport.dstConfigValue(vo, "steamcmdPath", null);
            if (override != null && !override.isBlank()) {
                candidates.add(0, override);
            }
        } catch (Exception e) {
            log.debug("读取 dst.steamcmdPath 失败: {}", e.getMessage());
        }
        return candidates;
    }

    private long dirBytes(DstEnv env, String containerDirs) {
        String cmd = "docker exec " + quote(env.containerName()) + " sh -c " + quote(
                "du -sb " + containerDirs + " 2>/dev/null | awk '{s+=$1} END{print s+0}'");
        var result = fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
        if (!result.isSuccess()) {
            return 0;
        }
        try {
            return Long.parseLong(result.getOutput().strip().split("\n")[0].strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private FileAccessService.CommandResult exec(DstEnv env, String containerCmd) {
        String cmd = "docker exec " + quote(env.containerName()) + " sh -c " + quote(containerCmd);
        return fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
    }

    private void cleanup(DstEnv env, String tmpRel) {
        try {
            exec(env, "rm -rf " + quote(DstConstants.containerPath(tmpRel)));
        } catch (Exception e) {
            log.warn("清理工坊下载临时目录失败: {}", e.getMessage());
        }
    }

    /** contentRel → 临时目录根（…/steamapps/workshop/content/322330/&lt;id&gt; → &lt;tmp&gt;） */
    private static String tmpRootOf(String contentRel) {
        return contentRel.replaceAll("/steamapps/workshop/content/.+$", "");
    }

    private static String quote(String s) {
        return DstConsoleService.shellQuote(s);
    }

    private static String safeErr(FileAccessService.CommandResult result) {
        String err = result.getError();
        String out = result.getOutput();
        String text = err != null && !err.isBlank() ? err : out;
        if (text == null) {
            return String.valueOf(result.getExitCode());
        }
        text = text.strip();
        return text.length() > 200 ? text.substring(0, 200) + "..." : text;
    }
}
