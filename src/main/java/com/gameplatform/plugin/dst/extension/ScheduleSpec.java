package com.gameplatform.plugin.dst.extension;

import lombok.Data;

import java.io.Serializable;

/**
 * 定时备份配置。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Data
public class ScheduleSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关联实例 ID */
    private Long instanceId;

    /** 是否启用定时备份 */
    private Boolean enabled = Boolean.FALSE;

    /** 每日备份时刻（小时，0-23） */
    private Integer backupHour = 4;

    /** 备份保留份数（超出删除最旧，0 表示不清理） */
    private Integer keepCount = 10;

    /** 上次触发日期（yyyy-MM-dd，防重启后同日重复触发） */
    private String lastRunDate;
}
