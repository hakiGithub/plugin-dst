package com.gameplatform.plugin.dst.controller;

import com.gameplatform.common.result.Result;
import com.gameplatform.common.result.ResultCode;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * 插件控制器基类：{@link DstPluginException} 统一映射。
 *
 * <p>宿主把插件控制器方法直接注册进主 DispatcherServlet 的 HandlerMapping，
 * 其异常解析器只扫描主上下文的 {@code @ControllerAdvice}——插件子容器里的
 * advice bean 不可见。业务异常因此靠基类 {@code @ExceptionHandler} 就地映射，
 * 否则落入宿主兜底处理器，前端只会看到笼统的 500"系统异常"。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
public abstract class DstBaseController {

    /**
     * 业务异常 → HTTP 200 + 业务码 + 真实消息
     * （插件前端 request.ts 按 code !== 200 抛 message 展示）。
     */
    @ExceptionHandler(DstPluginException.class)
    public Result<Void> handleDstPluginException(DstPluginException e) {
        int code = DstPluginException.BUSINESS.equals(e.getCode())
                ? ResultCode.FAILED.getCode()
                : ResultCode.INTERNAL_SERVER_ERROR.getCode();
        log.warn("插件业务异常: [{}] {}", e.getCode(), e.getMessage());
        return Result.fail(code, e.getMessage());
    }
}
