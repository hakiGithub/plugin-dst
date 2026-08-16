package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.extension.ScheduleSpec;
import com.gameplatform.plugin.dst.service.DstBackupService;
import com.gameplatform.plugin.dst.service.DstBackupService.BackupFile;
import com.gameplatform.plugin.dst.service.DstScheduleService;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DST 备份管理控制器：备份清单/创建（任务）/恢复（任务）/删除/下载 + 定时备份配置。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 备份管理", description = "集群备份/恢复/下载与定时备份配置")
@RestController
@RequestMapping("/api/plugin/dst/backup")
@RequiredArgsConstructor
@Validated
public class BackupController {

    private final DstBackupService backupService;
    private final DstScheduleService scheduleService;
    private final TaskService taskService;

    @Operation(summary = "备份文件列表")
    @GetMapping("/list")
    public Result<List<BackupFile>> list(@Parameter(description = "实例ID") @RequestParam Long instanceId) {
        return Result.success(backupService.listBackups(instanceId));
    }

    @Operation(summary = "创建备份（异步任务）", description = "提交 backup 任务，轮询任务结果")
    @PostMapping("/create")
    public Result<String> create(@RequestBody Map<String, Object> body) {
        return Result.success(submitBackupTask(getInstanceId(body), getKeepCount(body)));
    }

    @Operation(summary = "恢复备份（异步任务）", description = "要求服务器已停止，解包覆盖集群目录")
    @PostMapping("/restore")
    public Result<String> restore(@RequestBody Map<String, Object> body) {
        Long instanceId = getInstanceId(body);
        String backupName = (String) body.get("backupName");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("instanceId", instanceId);
        payload.put("action", "restore");
        payload.put("backupName", backupName);
        String taskId = taskService.submit(TaskSubmitRequest.builder()
                .taskType("backup")
                .source("DST")
                .scopeType("INSTANCE")
                .scopeKey(String.valueOf(instanceId))
                .payload(payload)
                .build());
        return Result.success(taskId);
    }

    @Operation(summary = "删除备份")
    @DeleteMapping("")
    public Result<Void> delete(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                               @Parameter(description = "备份文件名") @RequestParam String backupName) {
        backupService.deleteBackup(instanceId, backupName);
        return Result.success();
    }

    @Operation(summary = "下载备份")
    @GetMapping("/download")
    public ResponseEntity<byte[]> download(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                                           @Parameter(description = "备份文件名") @RequestParam String backupName) {
        byte[] data = backupService.downloadBackup(instanceId, backupName);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + backupName + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data);
    }

    @Operation(summary = "任务结果")
    @GetMapping("/task/{taskId}")
    public Result<TaskVO> task(@PathVariable String taskId) {
        return Result.success(taskService.getTask(taskId));
    }

    // ========== 定时备份配置 ==========

    @Operation(summary = "读取定时备份配置")
    @GetMapping("/schedule")
    public Result<ScheduleSpec> getSchedule(@Parameter(description = "实例ID") @RequestParam Long instanceId) {
        return Result.success(scheduleService.getSchedule(instanceId));
    }

    @Operation(summary = "保存定时备份配置")
    @PostMapping("/schedule")
    public Result<ScheduleSpec> saveSchedule(@RequestBody ScheduleSaveDTO dto) {
        return Result.success(scheduleService.saveSchedule(dto.instanceId(), dto.spec()));
    }

    /** 手动备份也走定时备份的保留份数配置 */
    private String submitBackupTask(Long instanceId, Integer keepCount) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("instanceId", instanceId);
        payload.put("action", "backup");
        if (keepCount != null) {
            payload.put("keepCount", keepCount);
        }
        return taskService.submit(TaskSubmitRequest.builder()
                .taskType("backup")
                .source("DST")
                .scopeType("INSTANCE")
                .scopeKey(String.valueOf(instanceId))
                .payload(payload)
                .build());
    }

    private static Long getInstanceId(Map<String, Object> body) {
        Object id = body.get("instanceId");
        if (id instanceof Number n) {
            return n.longValue();
        }
        throw new IllegalArgumentException("instanceId 不能为空");
    }

    private static Integer getKeepCount(Map<String, Object> body) {
        Object kc = body.get("keepCount");
        return kc instanceof Number n ? n.intValue() : null;
    }

    public record ScheduleSaveDTO(Long instanceId, ScheduleSpec spec) {
    }
}
