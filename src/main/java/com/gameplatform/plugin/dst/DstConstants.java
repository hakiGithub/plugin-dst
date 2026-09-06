package com.gameplatform.plugin.dst;

/**
 * DST 插件常量。
 *
 * <p>路径约定（linuxgsm-docker 部署形态）：
 * <ul>
 *   <li>InstanceFileService 的 relativePath 以容器数据卷 {@code /data} 为根</li>
 *   <li>LGSM 容器内 linuxgsm 用户 HOME = /data，Klei 集群目录在其下</li>
 *   <li>tmux 会话名 = LGSM_GAMESERVERNAME（dst.yml 中配置为 dstserver）</li>
 * </ul>
 *
 * <p>tmux 通道已于 2026-09-06 真容器实测（ADR-0002 修订）：会话名 dstserver、
 * 容器内用户 linuxgsm 均与默认值一致；socket 后缀运行时动态发现，无需配置。
 * 其余值（集群名/日志路径等）如与实际不符可通过
 * 实例 configInfo 的 {@code dst.clusterName} / {@code dst.tmuxSession} / {@code dst.logPath} 覆盖。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class DstConstants {

    private DstConstants() {
    }

    /** 实例 configInfo 中插件配置段的 key */
    public static final String CONFIG_KEY = "dst";

    /** 默认集群名（Klei 集群目录名） */
    public static final String DEFAULT_CLUSTER_NAME = "MyDediServer";

    /** 默认 tmux 会话名（= LGSM gameservername） */
    public static final String DEFAULT_TMUX_SESSION = "dstserver";

    /**
     * 容器内运行 LGSM/游戏进程的用户（LGSM 官方镜像固定为 linuxgsm）。
     * tmux server 的 socket 在 /tmp/tmux-&lt;uid&gt;/ 下，docker exec 必须以同一用户
     * 执行 tmux 客户端才能连上（否则报 error connecting to /tmp/tmux-0/default）。
     */
    public static final String DEFAULT_CONTAINER_USER = "linuxgsm";

    /** 集群目录相对容器 /data 的路径前缀 */
    public static final String KLEI_BASE = ".klei/DoNotStarveTogether/";

    /** 分片目录名：地面 */
    public static final String SHARD_MASTER = "Master";
    /** 分片目录名：洞穴 */
    public static final String SHARD_CAVES = "Caves";

    /** executeCommand 默认超时（秒级交互命令） */
    public static final long CMD_TIMEOUT_MS = 15_000L;

    /** 控制台查询任务的轮询间隔与总超时 */
    public static final long QUERY_POLL_INTERVAL_MS = 1_500L;
    public static final long QUERY_TOTAL_TIMEOUT_MS = 30_000L;

    /** 日志标记前缀：send-keys 注入 print("[DSTMARK:xxx] ...")，用于从日志中截取命令输出 */
    public static final String LOG_MARK_PREFIX = "[DSTMARK:";

    // ========== 集群内文件相对路径 ==========

    public static String clusterDir(String clusterName) {
        return KLEI_BASE + clusterName;
    }

    public static String clusterIni(String clusterName) {
        return clusterDir(clusterName) + "/cluster.ini";
    }

    public static String clusterToken(String clusterName) {
        return clusterDir(clusterName) + "/cluster_token.txt";
    }

    public static String serverIni(String clusterName, String shard) {
        return clusterDir(clusterName) + "/" + shard + "/server.ini";
    }

    public static String worldGenLua(String clusterName, String shard) {
        return clusterDir(clusterName) + "/" + shard + "/leveldataoverride.lua";
    }

    /** 分片服务器日志（解析控制台命令输出用） */
    public static String serverLog(String clusterName, String shard) {
        return clusterDir(clusterName) + "/" + shard + "/server_log.txt";
    }

    /** 分片聊天日志（游戏自动写；滚动历史在其同级 backup/server_chat_log/） */
    public static String chatLog(String clusterName, String shard) {
        return clusterDir(clusterName) + "/" + shard + "/server_chat_log.txt";
    }

    // ========== serverfiles（游戏安装目录，相对 /data） ==========

    /** LGSM 游戏安装目录相对 /data 的前缀 */
    public static final String SERVERFILES_BASE = "serverfiles/";

    /** 插件自有临时目录（工坊下载中转，相对 /data） */
    public static final String PLUGIN_TMP_BASE = "dst_plugin/ugc_tmp/";

    /** DST 创意工坊 app id */
    public static final String WORKSHOP_APP_ID = "322330";

    /** 分片标识 → 集群内目录名（master/caves → Master/Caves；非法抛参数异常） */
    public static String shardDir(String shard) {
        if ("master".equalsIgnoreCase(shard)) {
            return SHARD_MASTER;
        }
        if ("caves".equalsIgnoreCase(shard)) {
            return SHARD_CAVES;
        }
        throw new IllegalArgumentException("无效的分片标识: " + shard);
    }

    /** 游戏 UGC 根：serverfiles/ugc_mods/&lt;cluster&gt;（对齐 DMP &lt;install&gt;/ugc_mods/&lt;cluster&gt;，R6 实测项） */
    public static String ugcModsRoot(String clusterName) {
        return SERVERFILES_BASE + "ugc_mods/" + clusterName;
    }

    /** 分片 UGC mod 内容根目录（…/content/&lt;app&gt;） */
    public static String ugcContentDir(String clusterName, String shardDir) {
        return ugcModsRoot(clusterName) + "/" + shardDir + "/content/" + WORKSHOP_APP_ID;
    }

    /** 分片 UGC mod 内容目录 */
    public static String ugcModDir(String clusterName, String shardDir, String modId) {
        return ugcContentDir(clusterName, shardDir) + "/" + modId;
    }

    /** 分片 UGC acf 文件（游戏识别手动下载内容的关键，R6 实测项） */
    public static String ugcAcf(String clusterName, String shardDir) {
        return ugcModsRoot(clusterName) + "/" + shardDir + "/appworkshop_" + WORKSHOP_APP_ID + ".acf";
    }

    /** 非 UGC 本地 mod 目录 */
    public static String localModsDir(String modId) {
        return SERVERFILES_BASE + "mods/workshop-" + modId;
    }

    /** 工坊下载临时目录（相对 /data；steamcmd force_install_dir 指向它） */
    public static String ugcTmpRoot(String clusterName) {
        return PLUGIN_TMP_BASE + clusterName;
    }

    /** 临时目录的容器内绝对路径（executeCommand 场景） */
    public static String containerPath(String relativePath) {
        return "/data/" + relativePath;
    }
}
