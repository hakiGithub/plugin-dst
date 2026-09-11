package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.dto.DstDTOs.IniSaveDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.InstanceIdDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.TokenDTO;
import com.gameplatform.plugin.dst.dto.DstDTOs.WorldGenDTO;
import com.gameplatform.plugin.dst.service.DstConfigFileService;
import com.gameplatform.plugin.dst.service.DstConfigFileService.TokenState;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * DST 房间设置控制器（ADR-0003：直接读写实例目录的游戏配置文件）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 房间设置", description = "DST 集群配置 / token / 世界生成管理接口")
@RestController
@RequestMapping("/api/plugin/dst/settings")
@RequiredArgsConstructor
@Validated
public class SettingsController extends DstBaseController {

    private final DstConfigFileService configFileService;

    // ========== INI（cluster.ini / server.ini） ==========

    @Operation(summary = "读取 INI 配置", description = "file 取值 cluster / master / caves，返回节-键有序表")
    @GetMapping("/ini/{file}")
    public Result<Map<String, Map<String, String>>> readIni(
            @Parameter(description = "实例ID") @RequestParam Long instanceId,
            @PathVariable String file) {
        return Result.success(configFileService.readIni(instanceId, file));
    }

    @Operation(summary = "保存 INI 配置", description = "合并语义：文件中未知节键保留，已知键更新")
    @PostMapping("/ini")
    public Result<Void> saveIni(@Valid @RequestBody IniSaveDTO dto) {
        configFileService.writeIni(dto.getInstanceId(), dto.getFile(), dto.getSections());
        return Result.success();
    }

    // ========== token ==========

    @Operation(summary = "查询 token 状态", description = "仅返回是否已设置与掩码，不回传明文")
    @PostMapping("/token")
    public Result<TokenState> readToken(@Valid @RequestBody InstanceIdDTO dto) {
        return Result.success(configFileService.readToken(dto.getInstanceId()));
    }

    @Operation(summary = "保存 token", description = "写入 cluster_token.txt（覆盖）")
    @PutMapping("/token")
    public Result<Void> saveToken(@Valid @RequestBody TokenDTO dto) {
        configFileService.writeToken(dto.getInstanceId(), dto.getToken());
        return Result.success();
    }

    // ========== 世界生成 ==========

    @Operation(summary = "读取世界生成 lua", description = "shard 取值 master / caves")
    @GetMapping("/world")
    public Result<String> readWorld(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                                    @Parameter(description = "分片") @RequestParam(defaultValue = "master") String shard) {
        return Result.success(configFileService.readWorldGen(instanceId, shard));
    }

    @Operation(summary = "保存世界生成 lua", description = "覆盖 leveldataoverride.lua，重启分片并重生成世界后生效")
    @PostMapping("/world")
    public Result<Void> saveWorld(@Valid @RequestBody WorldGenDTO dto) {
        configFileService.writeWorldGen(dto.getInstanceId(), dto.getShard(), dto.getLua());
        return Result.success();
    }

    @Operation(summary = "世界生成预设")
    @GetMapping("/world/presets")
    public Result<Map<String, String>> presets(@Parameter(description = "分片") @RequestParam(defaultValue = "master") String shard) {
        return Result.success(configFileService.worldGenPresets(shard));
    }
}
