package com.gameplatform.plugin.dst.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;

/**
 * DST 定时备份配置资源（ADR-0004：定时能力为插件发明的能力，配置属插件元数据，
 * 存 ExtensionClient；备份产物本身仍是文件系统事实）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class ScheduleResource extends AbstractExtension<ScheduleSpec> {
}
