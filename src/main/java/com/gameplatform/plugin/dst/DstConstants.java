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
 * <p>这些值在真实容器上未逐一实测（风险 R2），如与实际不符可通过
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
}
