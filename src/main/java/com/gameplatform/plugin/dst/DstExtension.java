package com.gameplatform.plugin.dst;

import com.gameplatform.plugin.extension.GameEnhancementExtension;
import com.gameplatform.plugin.extension.PluginMenuDeclaration;
import lombok.extern.slf4j.Slf4j;
import org.pf4j.Extension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DST 游戏增强扩展点实现
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Extension
public class DstExtension implements GameEnhancementExtension {

    @Override
    public String getGameCode() {
        return "dst";
    }

    @Override
    public String getGameName() {
        return "饥荒联机版";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public String getDescription() {
        return "饥荒联机版（Don't Starve Together）服务器增强插件，提供控制台、集群配置、世界生成等管理功能";
    }

    @Override
    public Map<String, Object> getManifest() {
        Map<String, Object> manifest = new HashMap<>();
        manifest.put("gameCode", getGameCode());
        manifest.put("gameName", getGameName());
        manifest.put("version", getVersion());
        manifest.put("description", getDescription());

        Map<String, String> apiEndpoints = new HashMap<>();
        apiEndpoints.put("command", "/api/plugin/dst/console/command");
        apiEndpoints.put("broadcast", "/api/plugin/dst/console/broadcast");
        apiEndpoints.put("logs", "/api/plugin/dst/console/logs");
        apiEndpoints.put("clusterIni", "/api/plugin/dst/settings/ini/cluster");
        apiEndpoints.put("token", "/api/plugin/dst/settings/token");
        apiEndpoints.put("world", "/api/plugin/dst/settings/world");
        manifest.put("apiEndpoints", apiEndpoints);

        return manifest;
    }

    /**
     * 插件菜单清单（ADR-0001）。
     * <p>
     * 菜单 path 需与子应用前端路由（plugin-dst/frontend/src/router/index.ts）严格对齐。
     */
    @Override
    public List<PluginMenuDeclaration> getMenus() {
        return List.of(
                PluginMenuDeclaration.builder()
                        .title("服务器控制台").path("/console").icon("Monitor").order(1).build(),
                PluginMenuDeclaration.builder()
                        .title("房间设置").path("/settings").icon("Setting").order(10).build(),
                PluginMenuDeclaration.builder()
                        .title("玩家管理").path("/players").icon("User").order(20).build(),
                PluginMenuDeclaration.builder()
                        .title("玩家统计").path("/player-stats").icon("DataLine").order(25).build(),
                PluginMenuDeclaration.builder()
                        .title("Mod 管理").path("/mods").icon("Box").order(30).build(),
                PluginMenuDeclaration.builder()
                        .title("备份管理").path("/backup").icon("FolderOpened").order(40).build(),
                PluginMenuDeclaration.builder()
                        .title("定时任务").path("/schedules").icon("Timer").order(50).build()
        );
    }

    @Override
    public void onInstanceCreate(Long instanceId, Map<String, Object> config) {
        log.info("DST 实例创建: instanceId={}, config={}", instanceId, config);
    }

    @Override
    public void onInstanceStart(Long instanceId) {
        log.info("DST 实例启动: instanceId={}", instanceId);
    }

    @Override
    public void onInstanceStop(Long instanceId) {
        log.info("DST 实例停止: instanceId={}", instanceId);
    }

    @Override
    public void onInstanceDelete(Long instanceId) {
        log.info("DST 实例删除: instanceId={}", instanceId);
    }

    @Override
    public String getIcon() {
        return "assets/icon.png";
    }

    @Override
    public String getFrontendEntry() {
        return "index.html";
    }

    @Override
    public String getBasePackage() {
        return "com.gameplatform.plugin.dst";
    }
}
