package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.dto.DstDTOs.InstanceIdDTO;
import com.gameplatform.plugin.dst.extension.SamplingConfigSpec;
import com.gameplatform.plugin.dst.service.DstPlayerQueryService;
import com.gameplatform.plugin.dst.service.DstPlayerQueryService.ChatMessage;
import com.gameplatform.plugin.dst.service.DstPlayerQueryService.GanttEntry;
import com.gameplatform.plugin.dst.service.DstPlayerQueryService.StatisticsResult;
import com.gameplatform.plugin.dst.extension.UidMapSpec;
import com.gameplatform.plugin.dst.service.DstPlayerSamplingEngine;
import com.gameplatform.plugin.dst.service.DstPlayerService;
import com.gameplatform.plugin.dst.service.DstPlayerService.ListType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * DST 玩家管理控制器：名单（admin/block/whitelist）+ 采样查询
 * （甘特图/统计/聊天/历史玩家）+ 采样配置。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 玩家管理", description = "名单管理与玩家域查询")
@RestController
@RequestMapping("/api/plugin/dst/players")
@RequiredArgsConstructor
@Validated
public class PlayerController extends DstBaseController {

    private final DstPlayerService playerService;
    private final DstPlayerQueryService queryService;
    private final DstPlayerSamplingEngine samplingEngine;

    @Operation(summary = "读取名单", description = "type 取值 admin / block / whitelist")
    @GetMapping("/list")
    public Result<List<String>> list(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                                     @Parameter(description = "名单类型") @RequestParam String type) {
        return Result.success(playerService.readList(instanceId, type));
    }

    @Operation(summary = "保存名单（整表覆盖）")
    @PostMapping("/list")
    public Result<Void> save(@RequestBody PlayerListDTO dto) {
        playerService.writeList(dto.instanceId(), dto.type(), dto.userIds());
        return Result.success();
    }

    @Operation(summary = "添加用户 ID")
    @PostMapping("/entry")
    public Result<Void> add(@RequestBody PlayerEntryDTO dto) {
        playerService.addEntry(dto.instanceId(), dto.type(), dto.userId());
        return Result.success();
    }

    @Operation(summary = "移除用户 ID")
    @DeleteMapping("/entry")
    public Result<Void> remove(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                               @Parameter(description = "名单类型") @RequestParam String type,
                               @Parameter(description = "用户ID") @RequestParam String userId) {
        playerService.removeEntry(instanceId, type, userId);
        return Result.success();
    }

    @Operation(summary = "两个名单汇总")
    @PostMapping("/summary")
    public Result<Map<String, List<String>>> summary(@Valid @RequestBody InstanceIdDTO dto) {
        return Result.success(Map.of(
                "admin", playerService.readList(dto.getInstanceId(), "admin"),
                "block", playerService.readList(dto.getInstanceId(), "block")));
    }

    // ========== 玩家域查询 ==========

    @Operation(summary = "在线时长甘特图", description = "采样展开为区间并按 UID 合并；fromTs 0 表示整个保留期")
    @GetMapping("/gantt")
    public Result<List<GanttEntry>> gantt(@RequestParam Long instanceId,
                                          @RequestParam(defaultValue = "0") long fromTs) {
        return Result.success(queryService.gantt(instanceId, fromTs));
    }

    @Operation(summary = "在线统计", description = "人数序列（按粒度取峰值）+ 在线时长排行")
    @GetMapping("/statistics")
    public Result<StatisticsResult> statistics(@RequestParam Long instanceId,
                                               @RequestParam(defaultValue = "0") long fromTs,
                                               @RequestParam(defaultValue = "30") long granularityMinutes) {
        return Result.success(queryService.statistics(instanceId, fromTs, granularityMinutes));
    }

    @Operation(summary = "聊天记录", description = "解析 server_chat_log.txt（含 Whisper），不足行数从滚动历史补")
    @GetMapping("/chat")
    public Result<List<ChatMessage>> chat(@RequestParam Long instanceId,
                                          @RequestParam(defaultValue = "100") int lines,
                                          @RequestParam(defaultValue = "true") boolean needTime) {
        return Result.success(queryService.chat(instanceId, lines, needTime));
    }

    @Operation(summary = "历史玩家搜索", description = "uid/昵称模糊匹配；instanceId 缺省搜全量")
    @GetMapping("/uidmap")
    public Result<List<UidMapSpec>> uidMap(@RequestParam(required = false) Long instanceId,
                                           @RequestParam(required = false) String q,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return Result.success(queryService.uidMap(instanceId, q, page, size));
    }

    // ========== 采样配置 ==========

    @Operation(summary = "读取采样配置")
    @GetMapping("/sampling-config")
    public Result<SamplingConfigSpec> samplingConfig() {
        return Result.success(samplingEngine.getConfig());
    }

    @Operation(summary = "保存采样配置（间隔即甘特图粒度）")
    @PutMapping("/sampling-config")
    public Result<SamplingConfigSpec> saveSamplingConfig(@RequestBody SamplingConfigSpec body) {
        return Result.success(samplingEngine.saveConfig(body));
    }

    public record PlayerListDTO(Long instanceId, String type, List<String> userIds) {
    }

    public record PlayerEntryDTO(Long instanceId, String type, String userId) {
    }
}
