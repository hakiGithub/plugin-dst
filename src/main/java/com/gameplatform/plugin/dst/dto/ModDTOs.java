package com.gameplatform.plugin.dst.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * Mod 域 DTO 集合（modinfo 配置结构 / 工坊搜索条目）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class ModDTOs {

    private ModDTOs() {
    }

    /** modinfo.lua 的单个可配置项（DMP ConfigurationOption） */
    @Data
    public static class ConfigurationOptionDTO implements Serializable {
        private String name;
        private String label;
        private String hover;
        private List<OptionDTO> options;
        private Object defaultValue;
    }

    /** 配置项的可选值（DMP Option） */
    @Data
    public static class OptionDTO implements Serializable {
        private String description;
        private Object data;
        private String hover;
    }

    /** 工坊搜索/详情条目（ISteamRemoteStorage/GetPublishedFileDetails 字段子集） */
    @Data
    public static class WorkshopItemDTO implements Serializable {
        private String id;
        private String title;
        private String previewUrl;
        private Long fileSize;
        private Long timeUpdated;
        private Long subscriptions;
        private String description;
    }

    /** 工坊文本搜索结果（QueryFiles 分页） */
    @Data
    public static class WorkshopSearchResultDTO implements Serializable {
        private long total;
        private List<WorkshopItemDTO> rows;
    }

    /** 保存 mod 配置请求体 */
    @Data
    public static class ModConfigSaveDTO implements Serializable {
        private Long instanceId;
        private String shard;
        private String modId;
        /** optionName → 新值（整体替换该 mod 的 configuration_options，对齐 DMP） */
        private Map<String, Object> values;
    }
}
