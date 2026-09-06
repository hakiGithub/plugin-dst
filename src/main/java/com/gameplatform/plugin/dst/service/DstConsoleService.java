package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.FileAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * DST 控制台通道（ADR-0002）。
 *
 * <p>DST 没有 RCON，游戏内命令的唯一注入方式是进程 stdin。
 * linuxgsm-docker 部署形态下 LGSM 的控制台跑在容器内 tmux 会话里，且有两个实测约束
 * （2026-09-06 真容器 LGSM 官方镜像 gameservermanagers/gameserver:dst 验证）：
 * <ul>
 *   <li>tmux server 以容器内 linuxgsm 用户运行，socket 在 /tmp/tmux-&lt;uid&gt;/ 下，
 *       docker exec 必须加 {@code -u linuxgsm}，否则报
 *       error connecting to /tmp/tmux-0/default (No such file or directory)</li>
 *   <li>LGSM 用自定义 socket 启动 tmux（command_start.sh:
 *       socketname = 会话名-<uid文件后缀>），tmux 客户端必须带
 *       {@code -L <会话名>-<后缀>}；后缀运行时从 /tmp/tmux-$(id -u)/ 目录动态发现</li>
 * </ul>
 * 因此通道为：{@code docker exec -u linuxgsm <容器> tmux -L <socket> send-keys -t <会话> "<lua>" Enter}。
 *
 * <p>命令分两类：
 * <ul>
 *   <li>fire-and-forget（广播、关服等）：{@link #sendCommand}，send-keys 成功即返回</li>
 *   <li>需要输出（玩家列表等）：由 ConsoleQueryTaskHandler 驱动，
 *       send-keys 注入带标记的 print，再轮询分片 server_log.txt 截取标记之间的输出</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.1.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstConsoleService {

    private final DstInstanceSupport instanceSupport;
    private final FileAccessService fileAccessService;

    /**
     * 发送 fire-and-forget 控制台命令。
     *
     * @param instanceId 实例 ID
     * @param lua        DST 控制台 Lua 命令（如 c_announce("xx") / c_shutdown(true)）
     */
    public void sendCommand(Long instanceId, String lua) {
        if (lua == null || lua.isBlank()) {
            throw new DstPluginException(DstPluginException.CONSOLE, "控制台命令不能为空");
        }
        DstEnv env = instanceSupport.resolveEnv(instanceId);
        String socket = findTmuxSocket(env);
        if (socket == null) {
            throw new DstPluginException(DstPluginException.CONSOLE,
                    "容器内未发现运行中的 tmux 会话（服务器可能未启动或已停止）");
        }
        String cmd = String.format(
                "docker exec -u %s %s tmux -L %s send-keys -t %s %s Enter",
                env.containerUser(), env.containerName(), socket, env.tmuxSession(),
                shellQuote(lua.strip()));
        var result = fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
        if (!result.isSuccess()) {
            throw new DstPluginException(DstPluginException.CONSOLE,
                    "控制台命令发送失败（服务器可能未启动）: " + safeOutput(result));
        }
        log.info("DST 控制台命令已发送: instanceId={}, lua={}", instanceId, lua);
    }

    /**
     * tmux 会话是否存在（LGSM console 会话即游戏进程载体，保活进程信号用）。
     */
    public boolean hasTmuxSession(DstEnv env) {
        String socket = findTmuxSocket(env);
        if (socket == null) {
            return false;
        }
        String cmd = String.format(
                "docker exec -u %s %s tmux -L %s has-session -t %s",
                env.containerUser(), env.containerName(), socket, env.tmuxSession());
        return fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS).isSuccess();
    }

    /**
     * 发现 LGSM tmux socket 名（&lt;会话名&gt;-&lt;uid后缀&gt;）。
     *
     * <p>LGSM command_start.sh 以 {@code tmux -L "${sessionname}-$(cat <datadir>/<selfname>.uid)"}
     * 启动，socket 文件落在 /tmp/tmux-&lt;uid&gt;/ 下。为不依赖 datadir 路径约定，
     * 直接列出该目录取 mtime 最新的匹配项（服务器重启换后缀或残留旧 socket 时取活跃者）。
     *
     * @return socket 名；容器未运行 / 无 tmux server / 无匹配 socket 时返回 null
     */
    private String findTmuxSocket(DstEnv env) {
        String script = "ls -t /tmp/tmux-$(id -u)/ 2>/dev/null | grep '^" + env.tmuxSession() + "-' | head -n 1";
        String cmd = String.format("docker exec -u %s %s sh -c %s",
                env.containerUser(), env.containerName(), shellQuote(script));
        var result = fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
        // grep 无匹配时 head 仍退出 0，必须以输出为空判"无 socket"
        String output = result.getOutput();
        if (output == null || output.isBlank()) {
            return null;
        }
        return output.strip().lines().findFirst().orElse(null);
    }

    /**
     * 发送广播。
     */
    public void broadcast(Long instanceId, String message) {
        sendCommand(instanceId, "c_announce(" + luaQuote(message) + ")");
    }

    /**
     * 优雅关服（先存档）。
     */
    public void shutdown(Long instanceId) {
        sendCommand(instanceId, "c_shutdown(true)");
    }

    /**
     * 在容器内执行 shell 命令（保活进程检测等容器级检查用，非 Lua 注入通道）。
     */
    public FileAccessService.CommandResult executeInContainer(DstEnv env, String shellCmd) {
        String cmd = String.format("docker exec %s sh -c %s",
                env.containerName(), shellQuote(shellCmd));
        return fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
    }

    /**
     * 读取分片日志尾部（解析命令输出用）。
     *
     * @return 日志尾部文本（无换行保证，可能为空）
     */
    public String tailServerLog(DstEnv env, String shard, int lines) {
        String logPath = "/data/" + DstConstants.serverLog(env.clusterName(), shard);
        String cmd = String.format(
                "docker exec %s sh -c %s 2>/dev/null || true",
                env.containerName(), shellQuote("tail -n " + lines + " " + logPath));
        var result = fileAccessService.executeCommand(env.hostId(), cmd, DstConstants.CMD_TIMEOUT_MS);
        return result.isSuccess() ? result.getOutput() : "";
    }

    /** shell 单引号包裹（内部单引号转义为 '\'' ） */
    public static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Lua 字符串字面量（双引号包裹） */
    public static String luaQuote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
    }

    private static String safeOutput(FileAccessService.CommandResult result) {
        String output = result.getOutput();
        if (output != null && output.length() > 200) {
            output = output.substring(0, 200) + "...";
        }
        if (output == null || output.isBlank()) {
            output = result.getError();
        }
        return output == null ? String.valueOf(result.getExitCode()) : output;
    }
}
