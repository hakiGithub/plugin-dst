package com.gameplatform.plugin.dst.task;

import com.gameplatform.plugin.task.TaskHandler;
import com.gameplatform.plugin.task.TaskHandlerExtension;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * DST 插件任务处理器注册入口。
 *
 * <p>已注册的处理器：
 * <ul>
 *   <li>{@code console-query} → {@link ConsoleQueryTaskHandler}：控制台查询任务</li>
 *   <li>{@code backup} → {@link BackupTaskHandler}：备份/恢复任务</li>
 *   <li>{@code game-update} → {@link GameUpdateTaskHandler}：游戏更新任务</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Component
public class DstTaskHandlerExtension implements TaskHandlerExtension {

    private final Map<String, TaskHandler> handlers;

    public DstTaskHandlerExtension(ConsoleQueryTaskHandler consoleQueryTaskHandler,
                                    BackupTaskHandler backupTaskHandler,
                                    GameUpdateTaskHandler gameUpdateTaskHandler) {
        this.handlers = Map.of(
                "console-query", consoleQueryTaskHandler,
                "backup", backupTaskHandler,
                "game-update", gameUpdateTaskHandler);
        log.info("[DST] 任务处理器已注册: console-query / backup / game-update");
    }

    @Override
    public Map<String, TaskHandler> getTaskHandlers() {
        return handlers;
    }
}
