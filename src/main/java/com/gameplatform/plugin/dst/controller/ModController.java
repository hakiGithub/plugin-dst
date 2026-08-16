package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.service.DstModService;
import com.gameplatform.plugin.dst.service.DstModService.ModEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * DST Mod 管理控制器：modoverrides.lua 结构化读写 + 创意工坊信息。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST Mod 管理", description = "modoverrides.lua 管理与创意工坊查询")
@RestController
@RequestMapping("/api/plugin/dst/mods")
@RequiredArgsConstructor
@Validated
public class ModController {

    private final DstModService modService;

    @Operation(summary = "读取 mod 列表（含工坊标题）", description = "shard 取值 master / caves")
    @GetMapping("")
    public Result<List<ModEntry>> list(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                                       @Parameter(description = "分片") @RequestParam(defaultValue = "master") String shard) {
        List<ModEntry> mods = modService.listMods(instanceId, shard);
        if (!mods.isEmpty()) {
            Map<String, String> titles = modService.fetchTitles(
                    mods.stream().map(ModEntry::getWorkshopId).toList());
            mods.forEach(m -> m.setTitle(titles.get(m.getWorkshopId())));
        }
        return Result.success(mods);
    }

    @Operation(summary = "保存 mod 列表（重生成 modoverrides.lua）")
    @PostMapping("")
    public Result<Void> save(@RequestBody ModSaveDTO dto) {
        modService.saveMods(dto.instanceId(), dto.shard(), dto.mods());
        return Result.success();
    }

    @Operation(summary = "查询创意工坊 mod 信息")
    @GetMapping("/workshop")
    public Result<Map<String, String>> workshop(@Parameter(description = "工坊ID，逗号分隔") @RequestParam String ids) {
        return Result.success(modService.fetchTitles(List.of(ids.split(","))));
    }

    public record ModSaveDTO(Long instanceId, String shard, List<ModEntry> mods) {
    }
}
