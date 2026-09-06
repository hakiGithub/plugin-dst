package com.gameplatform.plugin.dst.extension;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 玩家采样单条记录的 spec（ADR-0006：插件发明的派生数据，落 ExtensionClient）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Data
public class PlayerSampleSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 采样时刻（epoch 毫秒，即 name 后缀） */
    private long ts;

    private List<PlayerEntry> players;

    /**
     * 采样到的单个在线玩家。
     */
    @Data
    public static class PlayerEntry implements Serializable {
        private static final long serialVersionUID = 1L;

        private String uid;
        private String nickname;
        private String prefab;
    }
}
