package com.gameplatform.plugin.dst;

import lombok.extern.slf4j.Slf4j;
import org.pf4j.Plugin;
import org.pf4j.PluginWrapper;

/**
 * DST（饥荒联机版）插件主类
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
public class DstPlugin extends Plugin {

    public DstPlugin(PluginWrapper wrapper) {
        super(wrapper);
    }

    @Override
    public void start() {
        log.info("DST 插件启动中...");
        log.info("插件ID: {}", wrapper.getPluginId());
        log.info("插件版本: {}", wrapper.getDescriptor().getVersion());
        log.info("DST 插件启动完成");
    }

    @Override
    public void stop() {
        log.info("DST 插件停止中...");
        log.info("DST 插件已停止");
    }

    @Override
    public void delete() {
        log.info("DST 插件卸载中...");
        super.delete();
    }
}
