package com.gameplatform.plugin.dst.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;

/**
 * 玩家采样资源（ADR-0006）。name = {@code <instanceId>-<epochMs>}。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class PlayerSampleResource extends AbstractExtension<PlayerSampleSpec> {
}
