package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.dto.DstDTOs.InstanceIdDTO;
import com.gameplatform.plugin.dst.service.DstPlayerService;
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
 * DST 玩家管理控制器：管理员名单 / 黑名单。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 玩家管理", description = "管理员名单与黑名单管理")
@RestController
@RequestMapping("/api/plugin/dst/players")
@RequiredArgsConstructor
@Validated
public class PlayerController {

    private final DstPlayerService playerService;

    @Operation(summary = "读取名单", description = "type 取值 admin / block")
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

    public record PlayerListDTO(Long instanceId, String type, List<String> userIds) {
    }

    public record PlayerEntryDTO(Long instanceId, String type, String userId) {
    }
}
