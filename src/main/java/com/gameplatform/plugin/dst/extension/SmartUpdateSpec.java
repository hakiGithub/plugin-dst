package com.gameplatform.plugin.dst.extension;

import lombok.Data;

import java.io.Serializable;

/**
 * 智能更新配置（ADR-0007：等待无人在线的更新策略）。
 *
 * <p>配置本体存 ExtensionClient（插件元数据）；每日触发计划存平台
 * ScheduleService（ADR-0008），本 spec 仅承载配置与最近一次检查状态。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Data
public class SmartUpdateSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关联实例 ID */
    private Long instanceId;

    /** 是否启用智能更新（启用即创建平台计划） */
    private Boolean enabled = Boolean.FALSE;

    /** 每日检查时刻：小时（0-23，本地时区） */
    private Integer hour = 4;

    /** 每日检查时刻：分钟（0-59） */
    private Integer minute = 0;

    // ==== 最近一次检查状态（供前端展示） ====

    /** 最近检查时间（ISO-8601 本地时间） */
    private String lastCheckTime;

    /** 最近检查到的本地版本 */
    private Integer lastLocalVersion;

    /** 最近检查到的服务端版本 */
    private Integer lastServerVersion;

    /** 最近检查/执行结果描述 */
    private String lastCheckResult;
}
