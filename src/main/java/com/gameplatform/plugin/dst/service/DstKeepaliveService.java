package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自动保活（双信号假死判定，R8）：
 * <ol>
 *   <li>进程信号：容器内 tmux 会话存在（tmux has-session 退出码）</li>
 *   <li>心跳信号：注入 print 后各分片 server_log 的 [HH:MM:SS] 时间戳是否前进
 *       （对齐 DMP dst/world.go:488-539 的逐世界检测，任一分片前进即视为心跳存活）</li>
 * </ol>
 * 双信号都异常才判假死执行重启——DST 开启 pause_when_empty 时空场日志
 * 时间戳本就停滞，纯日志心跳会误杀（R8 缓解）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstKeepaliveService {

    private static final Pattern LOG_TIMESTAMP_RE = Pattern.compile("\\[([0-9]{2}:[0-9]{2}:[0-9]{2})]");
    private static final String HEARTBEAT_MARK = "DST Keepalive";

    private final DstInstanceSupport instanceSupport;
    private final DstConsoleService consoleService;
    private final InstanceQueryService instanceQueryService;

    /** 上次观测到的日志时间戳（无状态 Handler 契约，状态收敛在此） */
    private final Map<Long, String> lastTimestamps = new ConcurrentHashMap<>();

    public TaskResult check(Long instanceId) {
        // resolveEnv 的"实例不存在"异常故意上抛：由处理器基座触发该实例的定时计划自清理
        DstEnv env = instanceSupport.resolveEnv(instanceId);

        boolean processAlive = isProcessAlive(env);
        String nowTs = readLogTimestamp(env);
        String prevTs = lastTimestamps.put(instanceId, nowTs == null ? "" : nowTs);
        boolean heartbeatAlive = nowTs != null && !nowTs.equals(prevTs);

        if (processAlive && (heartbeatAlive || prevTs == null)) {
            return TaskResult.success(Map.of("processAlive", true, "heartbeatAlive", heartbeatAlive),
                    "信号正常");
        }
        if (processAlive) {
            // 进程在但心跳停滞：可能是 pause_when_empty 空场（R8），不动作
            return TaskResult.success(Map.of("processAlive", true, "heartbeatAlive", false),
                    "进程存活，日志心跳停滞（空场或假死，暂不动作）");
        }
        if (heartbeatAlive) {
            return TaskResult.success(Map.of("processAlive", false, "heartbeatAlive", true),
                    "tmux 会话缺失但日志仍在前进，暂不动作");
        }

        // 双信号异常 → 拉起
        log.warn("[DST] 保活判定假死（进程缺失且心跳停滞），执行重启: instanceId={}", instanceId);
        boolean ok = instanceQueryService.restartInstance(instanceId);
        lastTimestamps.remove(instanceId);
        return ok
                ? TaskResult.success(Map.of("restarted", true), "检测到假死，已自动重启实例")
                : TaskResult.failure("检测到假死但自动重启失败，请人工介入");
    }

    /** tmux 会话存在性（LGSM console 会话即游戏进程载体） */
    private boolean isProcessAlive(DstEnv env) {
        var result = consoleService.executeInContainer(env,
                "tmux has-session -t " + env.tmuxSession() + " 2>/dev/null");
        return result.isSuccess();
    }

    /**
     * 注入心跳 print，1 秒后读两分片 server_log 末尾的 [HH:MM:SS] 时间戳，取最大者。
     *
     * @return 时间戳；两分片读取失败返回 null
     */
    private String readLogTimestamp(DstEnv env) {
        try {
            consoleService.sendCommand(env.instanceId(), "print('" + HEARTBEAT_MARK + "')");
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            log.debug("[DST] 保活心跳注入失败: instanceId={}, {}", env.instanceId(), e.getMessage());
            return null;
        }
        String latest = null;
        for (String shard : new String[]{"master", "caves"}) {
            try {
                String tail = consoleService.tailServerLog(env, shard, 20);
                Matcher m = LOG_TIMESTAMP_RE.matcher(tail);
                String last = null;
                while (m.find()) {
                    last = m.group(1);
                }
                if (last != null && (latest == null || last.compareTo(latest) > 0)) {
                    latest = last;
                }
            } catch (Exception e) {
                log.debug("[DST] 保活心跳读取失败: shard={}, {}", shard, e.getMessage());
            }
        }
        return latest;
    }
}
