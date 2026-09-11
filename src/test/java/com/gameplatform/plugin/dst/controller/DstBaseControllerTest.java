package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.common.result.ResultCode;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DstBaseController} 业务异常映射单测。
 */
class DstBaseControllerTest {

    private final DstBaseController controller = new DstBaseController() {
    };

    @Test
    void businessExceptionMapsToFailedCodeWithOriginalMessage() {
        Result<Void> result = controller.handleDstPluginException(
                new DstPluginException(DstPluginException.BUSINESS, "文本搜索需要在实例配置 dst.steamApiKey"));
        assertThat(result.getCode()).isEqualTo(ResultCode.FAILED.getCode());
        assertThat(result.getMessage()).contains("dst.steamApiKey");
    }

    @Test
    void nonBusinessExceptionMapsToInternalServerError() {
        Result<Void> result = controller.handleDstPluginException(
                new DstPluginException(DstPluginException.CONSOLE, "控制台通道不可用"));
        assertThat(result.getCode()).isEqualTo(ResultCode.INTERNAL_SERVER_ERROR.getCode());
        assertThat(result.getMessage()).isEqualTo("控制台通道不可用");
    }
}
