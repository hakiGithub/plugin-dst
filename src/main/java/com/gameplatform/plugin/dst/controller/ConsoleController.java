package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.dto.DstDTOs.BroadcastDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.ConsoleCommandDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.ConsoleQueryDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.InstanceIdDTO;
import com.gameplatform.plugin.dst.service.DstConsoleService;
import com.gameplatform.plugin.service.InstanceQueryService;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
import com.gameplatform.vo.InstanceVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * DST 服务器控制台控制器。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 控制台", description = "DST 服务器控制台与游戏内命令接口")
@RestController
@RequestMapping("/api/plugin/dst/console")
@RequiredArgsConstructor
@Validated
public class ConsoleController extends DstBaseController {

    private final DstConsoleService consoleService;
    private final InstanceQueryService instanceQueryService;
    private final TaskService taskService;

    /**
     * 实例运行状态（启停按钮 + 状态徽标）。
     */
    @Operation(summary = "获取实例状态")
    @PostMapping("/status")
    public Result<Map<String, Object>> getStatus(@Valid @RequestBody InstanceIdDTO dto) {
        InstanceVO vo = instanceQueryService.getInstanceById(dto.getInstanceId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runStatus", vo == null ? null : vo.getRunStatus());
        data.put("runStatusDesc", vo == null ? null : vo.getRunStatusDesc());
        return Result.success(data);
    }

    @Operation(summary = "启动实例")
    @PostMapping("/start")
    public Result<Boolean> start(@Valid @RequestBody InstanceIdDTO dto) {
        return Result.success(instanceQueryService.startInstance(dto.getInstanceId()));
    }

    @Operation(summary = "停止实例（平台适配器停止容器）")
    @PostMapping("/stop")
    public Result<Boolean> stop(@Valid @RequestBody InstanceIdDTO dto) {
        return Result.success(instanceQueryService.stopInstance(dto.getInstanceId()));
    }

    @Operation(summary = "重启实例")
    @PostMapping("/restart")
    public Result<Boolean> restart(@Valid @RequestBody InstanceIdDTO dto) {
        return Result.success(instanceQueryService.restartInstance(dto.getInstanceId()));
    }

    /**
     * 优雅关服（c_shutdown(true)，游戏内存档后退出，区别于 /stop 直接停容器）。
     */
    @Operation(summary = "优雅关服", description = "注入 c_shutdown(true)，存档后退出游戏进程")
    @PostMapping("/shutdown")
    public Result<Void> shutdown(@Valid @RequestBody InstanceIdDTO dto) {
        consoleService.shutdown(dto.getInstanceId());
        return Result.success();
    }

    /**
     * 发送任意控制台命令（fire-and-forget）。
     */
    @Operation(summary = "发送控制台命令", description = "向 tmux 会话注入 Lua 命令，不等待输出")
    @PostMapping("/command")
    public Result<Void> command(@Valid @RequestBody ConsoleCommandDTO dto) {
        consoleService.sendCommand(dto.getInstanceId(), dto.getCommand());
        return Result.success();
    }

    @Operation(summary = "全服广播")
    @PostMapping("/broadcast")
    public Result<Void> broadcast(@Valid @RequestBody BroadcastDTO dto) {
        consoleService.broadcast(dto.getInstanceId(), dto.getMessage());
        return Result.success();
    }

    /**
     * 服务器日志（容器 stdout，经平台实例日志通道）。
     */
    @Operation(summary = "获取服务器日志")
    @GetMapping("/logs")
    public Result<String> logs(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                               @Parameter(description = "行数") @RequestParam(defaultValue = "100") int lines) {
        return Result.success(instanceQueryService.getInstanceLogs(instanceId, lines));
    }

    /**
     * 控制台查询（异步任务）：注入命令并轮询日志截取输出。
     */
    @Operation(summary = "控制台查询", description = "提交 console-query 任务，轮询任务结果获取命令输出")
    @PostMapping("/query")
    public Result<String> query(@Valid @RequestBody ConsoleQueryDTO dto) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("instanceId", dto.getInstanceId());
        payload.put("lua", dto.getLua());
        payload.put("shard", dto.getShard() == null ? "master" : dto.getShard());
        String taskId = taskService.submit(TaskSubmitRequest.builder()
                .taskType("console-query")
                .source("DST")
                .scopeType("INSTANCE")
                .scopeKey(String.valueOf(dto.getInstanceId()))
                .payload(payload)
                .build());
        return Result.success(taskId);
    }

    @Operation(summary = "查询任务结果")
    @GetMapping("/query/{taskId}")
    public Result<TaskVO> queryResult(@PathVariable String taskId) {
        return Result.success(taskService.getTask(taskId));
    }

    /**
     * 游戏更新（异步任务）：LGSM 标准更新命令（steamcmd 更新 + 校验）。
     */
    @Operation(summary = "游戏更新", description = "提交 game-update 任务，建议停服后执行")
    @PostMapping("/update")
    public Result<String> update(@Valid @RequestBody InstanceIdDTO dto) {
        String taskId = taskService.submit(TaskSubmitRequest.builder()
                .taskType("game-update")
                .source("DST")
                .scopeType("INSTANCE")
                .scopeKey(String.valueOf(dto.getInstanceId()))
                .payload(Map.of("instanceId", dto.getInstanceId()))
                .build());
        return Result.success(taskId);
    }
}
