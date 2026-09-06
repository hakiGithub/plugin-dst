package com.gameplatform.plugin.dst.extension;

import lombok.Data;

import java.io.Serializable;

/**
 * 历史 UID→昵称映射（ADR-0006：uid+instanceId 复合唯一，对 DMP uid 单主键
 * "跨实例互相覆盖"的修正）。name = {@code <uid>:<instanceId>}，永久保留。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Data
public class UidMapSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Klei 用户 ID（KU_xxx） */
    private String uid;

    private Long instanceId;

    private String nickname;

    /** 最近一次在线时刻（epoch 毫秒） */
    private long lastSeen;
}
