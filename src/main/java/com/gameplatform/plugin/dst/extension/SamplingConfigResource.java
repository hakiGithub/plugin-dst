package com.gameplatform.plugin.dst.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;

/**
 * 玩家采样全局配置资源（单例，name = "sampling-config"）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class SamplingConfigResource extends AbstractExtension<SamplingConfigSpec> {
}
