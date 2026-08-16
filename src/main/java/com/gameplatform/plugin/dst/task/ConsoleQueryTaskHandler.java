package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.dst.service.DstInstanceSupport;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.task.TaskContext;
import com.gameplatform.plugin.task.TaskHandler;
import com.gameplatform.plugin.task.TaskPayload;
import com.gameplatform.plugin.task.TaskResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 控制台查询任务（ADR-0002：需要输出的控制台命令）。
 *
 * <p>执行流程：向 tmux 注入带唯一标记的 print 包裹的用户命令，
 * 轮询分片 server_log.txt，截取两个标记之间的行作为输出。
 *
 * <p>payload 参数：
 * <ul>
 *   <li>{@code instanceId}：实例 ID（必填）</li>
 *   <li>{@code lua}：Lua 命令（必填，如 TheNet:GetClientTable()）</li>
 *   <li>{@code shard}：master / caves（默认 master）</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsoleQueryTaskHandler implements TaskHandler {

    private final DstConsoleService consoleService;
    private final DstInstanceSupport instanceSupport;

    @Override
    public String getType() {
        return "console-query";
    }

    @Override
    public String getDisplayName() {
        return "DST 控制台查询";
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
        return DstConstants.QUERY_TOTAL_TIMEOUT_MS + 10_000L;
    }

    @Override
    public void onSubmit(com.gameplatform.plugin.task.TaskSubmitContext ctx) {
        Long instanceId = ctx.getPayload().getLong("instanceId");
        String lua = ctx.getPayload().getString("lua");
        if (instanceId == null) {
            throw new IllegalArgumentException("instanceId 不能为空");
        }
        if (lua == null || lua.isBlank()) {
            throw new IllegalArgumentException("lua 命令不能为空");
        }
    }

    @Override
    public TaskResult execute(TaskContext context, TaskPayload payload) throws Exception {
        Long instanceId = payload.getLong("instanceId");
        String lua = payload.getString("lua");
        String shard = payload.getString("shard", DstConstants.SHARD_MASTER);

        DstEnv env = instanceSupport.resolveEnv(instanceId);
        String mark = UUID.randomUUID().toString().substring(0, 8);
        String beginMark = DstConstants.LOG_MARK_PREFIX + mark + "] BEGIN";
        String endMark = DstConstants.LOG_MARK_PREFIX + mark + "] END";

        context.log("发送命令到分片 " + shard + ": " + lua);
        // print 输出进 server_log.txt；命令结果通常也是 print/ tostring 风格输出
        consoleService.sendCommand(instanceId,
                "print(" + DstConsoleService.luaQuote(beginMark) + ") " + lua.strip()
                        + " print(" + DstConsoleService.luaQuote(endMark) + ")");

        long deadline = System.currentTimeMillis() + DstConstants.QUERY_TOTAL_TIMEOUT_MS;
        String output = null;
        while (System.currentTimeMillis() < deadline) {
            if (context.isCancelled() || context.isTimeout()) {
                return TaskResult.failure("任务已取消或超时");
            }
            Thread.sleep(DstConstants.QUERY_POLL_INTERVAL_MS);
            String tail = consoleService.tailServerLog(env, shard, 80);
            String extracted = extractBetween(tail, beginMark, endMark);
            if (extracted != null) {
                output = extracted;
                break;
            }
            context.reportProgress(30, "等待服务器日志输出...");
        }

        if (output == null) {
            return TaskResult.failure("在 " + DstConstants.QUERY_TOTAL_TIMEOUT_MS + "ms 内未在日志中捕获到命令输出"
                    + "（服务器可能未启动，或日志路径不符，见 DstConstants 注释）");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("output", output.strip());
        context.log("命令输出已捕获（" + output.strip().split("\n").length + " 行）");
        return TaskResult.success(data);
    }

    /** 截取 begin 之后、end 之前的文本；begin 尚未出现返回 null */
    static String extractBetween(String log, String beginMark, String endMark) {
        int begin = log.indexOf(beginMark);
        if (begin < 0) {
            return null;
        }
        begin += beginMark.length();
        int end = log.indexOf(endMark, begin);
        if (end < 0) {
            // begin 已出现但 end 未到：命令仍在执行，继续等
            return null;
        }
        return log.substring(begin, end);
    }

    @Override
    public String getResultSummary(TaskResult result) {
        if (result.isSuccess()) {
            Object output = result.getData() != null ? result.getData().get("output") : null;
            String text = output == null ? "" : output.toString();
            return "输出 " + text.split("\n").length + " 行";
        }
        return result.getMessage();
    }

    @Override
    public String getMutexKey(TaskPayload payload) {
        // 同一实例的控制台查询互斥，避免多命令输出交叉污染日志截取
        Long instanceId = payload.getLong("instanceId");
        return instanceId == null ? "" : "dst-console-" + instanceId;
    }
}
