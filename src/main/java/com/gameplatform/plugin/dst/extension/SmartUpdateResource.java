package com.gameplatform.plugin.dst.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;

/**
 * DST 智能更新配置资源（ADR-0007：配置属插件元数据，存 ExtensionClient）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class SmartUpdateResource extends AbstractExtension<SmartUpdateSpec> {
}
