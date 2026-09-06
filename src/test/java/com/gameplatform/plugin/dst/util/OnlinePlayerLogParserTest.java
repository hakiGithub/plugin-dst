package com.gameplatform.plugin.dst.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OnlinePlayerLogParser} 单测：锚点块提取、[Host] 剔除、去重保序。
 */
class OnlinePlayerLogParserTest {

    private static final String LOG_TAIL = """
            [2026-09-06 12:00:00]: [00:00:01]: Sim Unpaused
            [2026-09-06 12:00:01]: playerlist 99999999 [0] KU_aaa1111 <-@dmp@-> Alice <-@dmp@-> wilson
            playerlist 99999999 [1] KU_bbb2222 <-@dmp@->  Bob <-@dmp@-> wickerbottom
            playerlist 99999999 [2] [Host] <-@dmp@-> Host <-@dmp@-> wilson
            [2026-09-06 12:05:01]: playerlist 99999999 [0] KU_aaa1111 <-@dmp@-> Alice <-@dmp@-> wilson
            playerlist 99999999 [1] KU_ccc3333 <-@dmp@-> Carol <-@dmp@-> wx78
            playerlist 99999999 [0] KU_aaa1111 <-@dmp@-> Alice <-@dmp@-> wilson
            playerlist 99999999 [1] KU_bbb2222 <-@dmp@-> Bob <-@dmp@-> wx78
            """;

    @Test
    void parse_extractsNewestBlockOnly() {
        List<OnlinePlayerLogParser.PlayerEntry> players = OnlinePlayerLogParser.parse(LOG_TAIL);
        // 只取最后一个采样块（从末尾反向扫到最近的 [0] 锚点），不混入 12:00/12:05 的旧块
        assertThat(players).hasSize(2);
        assertThat(players.get(0).uid).isEqualTo("KU_aaa1111");
        assertThat(players.get(0).nickname).isEqualTo("Alice");
        assertThat(players.get(0).prefab).isEqualTo("wilson");
        assertThat(players.get(1).uid).isEqualTo("KU_bbb2222");
    }

    @Test
    void parse_hostEntryExcluded() {
        // [Host] 行 uid 非 KU_ 前缀，正则天然排除
        List<OnlinePlayerLogParser.PlayerEntry> players =
                OnlinePlayerLogParser.parse("playerlist 99999999 [0] [Host] <-@dmp@-> Host <-@dmp@-> wilson");
        assertThat(players).isEmpty();
    }

    @Test
    void parse_deduplicatesSameUidKeepingOrder() {
        String log = """
                playerlist 99999999 [0] KU_aaa1111 <-@dmp@-> Alice <-@dmp@-> wilson
                playerlist 99999999 [1] KU_aaa1111 <-@dmp@-> Alice <-@dmp@-> wilson
                playerlist 99999999 [2] KU_bbb2222 <-@dmp@-> Bob <-@dmp@-> wx78
                """;
        List<OnlinePlayerLogParser.PlayerEntry> players = OnlinePlayerLogParser.parse(log);
        assertThat(players).hasSize(2);
        assertThat(players.stream().map(p -> p.uid)).containsExactly("KU_aaa1111", "KU_bbb2222");
    }

    @Test
    void parse_emptyOrNoAnchorYieldsEmpty() {
        assertThat(OnlinePlayerLogParser.parse(null)).isEmpty();
        assertThat(OnlinePlayerLogParser.parse("")).isEmpty();
        assertThat(OnlinePlayerLogParser.parse("[12:00:00]: Some random log line")).isEmpty();
    }

    @Test
    void injectionLua_containsAnchorAndMarker() {
        assertThat(OnlinePlayerLogParser.CLIENT_TABLE_LUA)
                .contains("TheNet:GetClientTable()")
                .contains("99999999")
                .contains("<-@dmp@->");
    }
}
