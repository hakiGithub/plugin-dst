package com.gameplatform.plugin.dst.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * DST 插件 P1 请求 DTO 集合。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class DstDTOs {

    private DstDTOs() {
    }

    @Data
    public static class InstanceIdDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
    }

    @Data
    public static class ConsoleCommandDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        @NotBlank(message = "命令不能为空")
        private String command;
    }

    @Data
    public static class BroadcastDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        @NotBlank(message = "广播内容不能为空")
        private String message;
    }

    @Data
    public static class ConsoleQueryDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        @NotBlank(message = "lua 命令不能为空")
        private String lua;
        /** master / caves，默认 master */
        private String shard;
    }

    @Data
    public static class TokenDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        @NotBlank(message = "token 不能为空")
        private String token;
    }

    @Data
    public static class IniSaveDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        /** cluster / master / caves */
        @NotBlank(message = "file 不能为空")
        private String file;
        /** 节 → (键 → 值)，合并语义：未知节键保留 */
        @NotNull(message = "sections 不能为空")
        private java.util.Map<String, java.util.Map<String, String>> sections;
    }

    @Data
    public static class WorldGenDTO {
        @NotNull(message = "instanceId 不能为空")
        private Long instanceId;
        /** master / caves */
        @NotBlank(message = "shard 不能为空")
        private String shard;
        @NotBlank(message = "lua 内容不能为空")
        private String lua;
    }
}
