package com.gameplatform.plugin.dst.exception;

import lombok.Getter;

/**
 * DST 插件统一业务异常。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Getter
public class DstPluginException extends RuntimeException {

    public static final String BUSINESS = "BUSINESS";
    public static final String CONSOLE = "CONSOLE";
    public static final String FILE = "FILE";

    private final String code;

    public DstPluginException(String code, String message) {
        super(message);
        this.code = code;
    }

    public DstPluginException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
}
