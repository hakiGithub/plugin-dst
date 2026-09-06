package com.gameplatform.plugin.dst.extension;

import lombok.Data;

import java.io.Serializable;

/**
 * 玩家采样全局配置（单例记录，name = "sampling-config"）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Data
public class SamplingConfigSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 采样间隔（分钟，1-60；间隔即甘特图粒度） */
    private Integer intervalMinutes = 5;

    /** 采样数据保留天数（可配，默认 30） */
    private Integer retentionDays = 30;
}
