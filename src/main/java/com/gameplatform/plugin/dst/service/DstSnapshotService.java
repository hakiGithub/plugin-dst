package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.InstanceFileService;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.vo.InstanceVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DST 原生回档快照（save/session/&lt;sessionID&gt;/ 下的存档轮转点，非自建格式）。
 *
 * <p>列表/删除均直译 DMP dst/utils.go:722-782 与 dst/room.go:568-606；
 * sessionID 从各分片 save/shardindex 的 {@code session_id="..."} 提取。
 * 删除遵循 DMP"删前停服、删后启动"；保留数量由 cluster.ini max_snapshots
 * 控制，游戏自行轮转，插件不管。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstSnapshotService {

    private static final Pattern SESSION_ID_RE = Pattern.compile("session_id=\"(.+)\",");
    private static final Pattern SNAPSHOT_NAME_RE = Pattern.compile("\\d{1,10}");

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;
    private final DstConsoleService consoleService;
    private final InstanceQueryService instanceQueryService;

    public record SnapshotFile(String shard, String name, long size, long lastModified) {
    }

    /**
     * 列出两分片的回档快照（跳过 .meta）。
     */
    public List<SnapshotFile> listSnapshots(Long instanceId) {
        DstEnv env = instanceSupport.resolveEnv(instanceId);
        List<SnapshotFile> snapshots = new ArrayList<>();
        for (String shardDir : List.of(DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES)) {
            try {
                String sessionDir = sessionDir(env, shardDir);
                if (sessionDir == null) {
                    continue;
                }
                for (var f : instanceFileService.listFiles(instanceId, sessionDir)) {
                    if (f.isDirectory() || f.getName().endsWith(".meta")) {
                        continue;
                    }
                    snapshots.add(new SnapshotFile(shardDir, f.getName(), f.getSize(), f.getLastModified()));
                }
            } catch (Exception e) {
                // 分片未创建/尚未产生存档：按无快照处理
                log.debug("读取分片快照失败（按无快照处理）: shard={}, {}", shardDir, e.getMessage());
            }
        }
        return snapshots;
    }

    /**
     * 删除指定编号的回档快照（含 .meta），两分片同号一起删（对齐 DMP
     * handler.go:564-621 的全分片删除语义，保证 Master/Caves 配对一致）。
     * 运行中实例先优雅关服、删后自动启动。
     *
     * @param name 快照文件名（纯数字）
     * @return 删除的文件数
     */
    public int deleteSnapshot(Long instanceId, String name) {
        if (name == null || !SNAPSHOT_NAME_RE.matcher(name).matches()) {
            throw new DstPluginException(DstPluginException.FILE, "非法的快照名: " + name);
        }
        DstEnv env = instanceSupport.resolveEnv(instanceId);

        boolean wasRunning;
        try {
            wasRunning = stopIfRunning(instanceId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DstPluginException(DstPluginException.BUSINESS, "等待实例停止时被中断，未执行删除");
        }
        int deleted = 0;
        try {
            for (String shardDir : List.of(DstConstants.SHARD_MASTER, DstConstants.SHARD_CAVES)) {
                String sessionDir = sessionDir(env, shardDir);
                if (sessionDir == null) {
                    continue;
                }
                for (String file : List.of(name, name + ".meta")) {
                    try {
                        instanceFileService.deleteFile(instanceId, sessionDir + "/" + file);
                        deleted++;
                    } catch (Exception e) {
                        log.debug("删除快照文件失败（可能不存在）: {}, {}", file, e.getMessage());
                    }
                }
            }
        } finally {
            if (wasRunning) {
                log.info("快照删除完成，重新启动实例: instanceId={}", instanceId);
                instanceQueryService.startInstance(instanceId);
            }
        }
        if (deleted == 0) {
            throw new DstPluginException(DstPluginException.FILE, "快照不存在或已被删除: " + name);
        }
        return deleted;
    }

    // ========== 内部 ==========

    /** shardindex → save/session/&lt;sessionID&gt; 相对路径；无存档返回 null */
    private String sessionDir(DstEnv env, String shardDir) {
        String indexPath = DstConstants.clusterDir(env.clusterName()) + "/" + shardDir + "/save/shardindex";
        if (!instanceFileService.exists(env.instanceId(), indexPath)) {
            return null;
        }
        String content = instanceFileService.readTextFile(env.instanceId(), indexPath);
        Matcher m = SESSION_ID_RE.matcher(content == null ? "" : content);
        if (!m.find()) {
            return null;
        }
        return DstConstants.clusterDir(env.clusterName()) + "/" + shardDir + "/save/session/" + m.group(1);
    }

    /**
     * 运行中则优雅关服（c_shutdown(true)）并轮询等待，最长 60 秒。
     *
     * @return 调用前是否处于运行状态
     */
    private boolean stopIfRunning(Long instanceId) throws InterruptedException {
        if (!isRunning(instanceId)) {
            return false;
        }
        log.info("删除快照前先优雅关服: instanceId={}", instanceId);
        consoleService.shutdown(instanceId);
        long deadline = System.currentTimeMillis() + 60_000L;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(2000);
            if (!isRunning(instanceId)) {
                return true;
            }
        }
        throw new DstPluginException(DstPluginException.BUSINESS,
                "等待实例停止超时（60s），未执行删除；请手动停止后重试");
    }

    /** runStatus == 1（RUNNING）判定；状态值属 R2 实测项 */
    private boolean isRunning(Long instanceId) {
        InstanceVO vo = instanceQueryService.getInstanceById(instanceId);
        return vo != null && "1".equals(String.valueOf(vo.getRunStatus()));
    }
}
