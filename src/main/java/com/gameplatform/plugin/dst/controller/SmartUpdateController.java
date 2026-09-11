package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.plugin.dst.extension.SmartUpdateSpec;
import com.gameplatform.plugin.dst.service.DstSmartUpdateService;
import com.gameplatform.plugin.dst.service.DstVersionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

/**
 * DST 智能更新配置与状态接口（ADR-0007）。
 *
 * <p>统一管理页（schedule-domain/01，待实施）对接本控制器；
 * POST /check 只做版本检查，不触发更新。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Tag(name = "DST 智能更新", description = "无人在线时自动执行更新的配置与状态")
@RestController
@RequestMapping("/api/plugin/dst/smart-update")
@RequiredArgsConstructor
@Validated
public class SmartUpdateController extends DstBaseController {

    private final DstSmartUpdateService smartUpdateService;
    private final DstVersionService versionService;

    /**
     * 配置 + 最近检查状态 + 本地版本 + 服务端版本（仅缓存值，不发起网络请求）。
     */
    @Operation(summary = "获取智能更新配置与状态")
    @GetMapping("/{instanceId}")
    public Result<Map<String, Object>> get(@PathVariable Long instanceId) {
        SmartUpdateSpec config = smartUpdateService.getConfig(instanceId);
        OptionalInt local = versionService.getLocalVersion(instanceId);
        OptionalInt cachedServer = versionService.getCachedServerVersion();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("config", config);
        data.put("localVersion", local.isPresent() ? local.getAsInt() : null);
        data.put("serverVersion", cachedServer.isPresent() ? cachedServer.getAsInt() : null);
        return Result.success(data);
    }

    /**
     * 保存配置（启用/停用同步创建/删除平台计划）。
     */
    @Operation(summary = "保存智能更新配置")
    @PutMapping("/{instanceId}")
    public Result<SmartUpdateSpec> save(@PathVariable Long instanceId,
                                        @RequestBody SmartUpdateSpec body) {
        return Result.success(smartUpdateService.saveConfig(instanceId, body));
    }

    /**
     * 立即版本检查（读本地 + 查服务端并刷新缓存；不触发更新）。
     *
     * <p>论坛与降级 API 全部失败时可能阻塞数十秒，前端需有加载态。
     */
    @Operation(summary = "立即版本检查（不触发更新）")
    @PostMapping("/{instanceId}/check")
    public Result<DstVersionService.UpdateCheck> check(@PathVariable Long instanceId) {
        DstVersionService.UpdateCheck check = versionService.check(instanceId);
        // 复用检查状态记录（仅版本检查，不改变执行状态）
        smartUpdateService.recordManualCheck(instanceId, check);
        return Result.success(check);
    }
}
