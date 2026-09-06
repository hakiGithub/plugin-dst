package com.gameplatform.plugin.dst.extension;

import com.gameplatform.api.extension.AbstractExtension;
import com.gameplatform.plugin.extension.ExtensionModel;
import com.gameplatform.plugin.extension.Strategy;

/**
 * 历史 UID 映射资源（ADR-0006）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@ExtensionModel(strategy = Strategy.MODEL_ISOLATED)
public class UidMapResource extends AbstractExtension<UidMapSpec> {
}
