package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.dto.ModDTOs;
import com.gameplatform.plugin.dst.service.DstModService;
import com.gameplatform.plugin.dst.service.DstModService.ModEntry;
import com.gameplatform.plugin.dst.service.DstWorkshopService;
import com.gameplatform.plugin.task.TaskService;
import com.gameplatform.plugin.task.TaskSubmitRequest;
import com.gameplatform.plugin.task.TaskVO;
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
 * DST Mod 管理控制器：modoverrides/modinfo 读写 + 创意工坊搜索与下载。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST Mod 管理", description = "modoverrides.lua 管理、mod 配置与创意工坊下载")
@RestController
@RequestMapping("/api/plugin/dst/mods")
@RequiredArgsConstructor
@Validated
public class ModController extends DstBaseController {

    private final DstModService modService;
    private final DstWorkshopService workshopService;
    private final TaskService taskService;

    @Operation(summary = "读取 mod 列表（含工坊标题与配置值）", description = "shard 取值 master / caves")
    @GetMapping("")
    public Result<List<ModEntry>> list(@Parameter(description = "实例ID") @RequestParam Long instanceId,
                                       @Parameter(description = "分片") @RequestParam(defaultValue = "master") String shard) {
        List<ModEntry> mods = modService.listMods(instanceId, shard);
        List<String> workshopIds = mods.stream()
                .map(ModEntry::getKey)
                .filter(k -> k.startsWith("workshop-"))
                .map(k -> k.substring("workshop-".length()))
                .toList();
        if (!workshopIds.isEmpty()) {
            Map<String, String> titles = workshopService.fetchTitles(workshopIds);
            mods.forEach(m -> {
                if (m.getKey().startsWith("workshop-")) {
                    m.setTitle(titles.get(m.getKey().substring("workshop-".length())));
                }
            });
        }
        return Result.success(mods);
    }

    @Operation(summary = "保存 mod 列表（重生成 modoverrides.lua；批量删除=传回剔除后的列表）")
    @PostMapping("")
    public Result<Void> save(@RequestBody ModSaveDTO dto) {
        modService.saveMods(dto.instanceId(), dto.shard(), dto.mods());
        return Result.success();
    }

    @Operation(summary = "查询创意工坊 mod 信息")
    @GetMapping("/workshop")
    public Result<Map<String, String>> workshop(@Parameter(description = "工坊ID，逗号分隔") @RequestParam String ids) {
        return Result.success(workshopService.fetchTitles(List.of(ids.split(","))));
    }

    @Operation(summary = "文本搜索创意工坊", description = "需要实例配置 dst.steamApiKey（QueryFiles 接口要求）")
    @GetMapping("/search")
    public Result<ModDTOs.WorkshopSearchResultDTO> search(@RequestParam Long instanceId,
                                                          @RequestParam(defaultValue = "") String text,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(workshopService.search(text, page, pageSize, instanceId));
    }

    @Operation(summary = "提交工坊 mod 下载任务", description = "异步任务，返回 taskId 供 /download/{taskId} 轮询进度")
    @PostMapping("/download")
    public Result<String> download(@RequestBody ModDownloadDTO dto) {
        String taskId = taskService.submit(TaskSubmitRequest.builder()
                .taskType("mod-download")
                .source("DST")
                .scopeType("INSTANCE")
                .scopeKey(String.valueOf(dto.instanceId()))
                .payload(Map.of("instanceId", dto.instanceId(), "modId", dto.modId().strip()))
                .build());
        return Result.success(taskId);
    }

    @Operation(summary = "查询下载任务状态（进度/日志）")
    @GetMapping("/download/{taskId}")
    public Result<TaskVO> downloadStatus(@PathVariable String taskId) {
        return Result.success(taskService.getTask(taskId));
    }

    @Operation(summary = "读取 mod 配置结构（modinfo.lua 的 configuration_options）")
    @GetMapping("/config-structure")
    public Result<List<ModDTOs.ConfigurationOptionDTO>> configStructure(
            @RequestParam Long instanceId,
            @RequestParam(defaultValue = "master") String shard,
            @RequestParam String modId) {
        return Result.success(modService.getModInfo(instanceId, shard, modId));
    }

    @Operation(summary = "保存 mod 配置值（整体替换该 mod 的 configuration_options 并确保启用）")
    @PutMapping("/config-value")
    public Result<Void> configValue(@RequestBody ModDTOs.ModConfigSaveDTO dto) {
        modService.saveModConfig(dto.getInstanceId(), dto.getShard(), dto.getModId(), dto.getValues());
        return Result.success();
    }

    public record ModSaveDTO(Long instanceId, String shard, List<ModEntry> mods) {
    }

    public record ModDownloadDTO(Long instanceId, String modId) {
    }
}
