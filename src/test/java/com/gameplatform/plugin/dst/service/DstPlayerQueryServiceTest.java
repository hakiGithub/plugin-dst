package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.extension.PlayerSampleSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 玩家域纯函数单测：甘特图区间合并、聊天绝对时间换算。
 */
class DstPlayerQueryServiceTest {

    private static PlayerSampleSpec sample(long ts, String uid, String nickname, String prefab) {
        PlayerSampleSpec s = new PlayerSampleSpec();
        s.setTs(ts);
        PlayerSampleSpec.PlayerEntry p = new PlayerSampleSpec.PlayerEntry();
        p.setUid(uid);
        p.setNickname(nickname);
        p.setPrefab(prefab);
        List<PlayerSampleSpec.PlayerEntry> players = new ArrayList<>();
        players.add(p);
        s.setPlayers(players);
        return s;
    }

    @Test
    void mergeSegments_adjacentSamplesExtendSegment() {
        long base = 1_700_000_000_000L;
        List<PlayerSampleSpec> samples = List.of(
                sample(base, "KU_a", "Alice", "wilson"),
                sample(base + 5 * 60_000L, "KU_a", "Alice", "wilson"),
                sample(base + 10 * 60_000L, "KU_a", "Alice", "wilson"));
        List<DstPlayerQueryService.GanttEntry> merged =
                DstPlayerQueryService.mergeSegments(samples, 5 * 60_000L);
        // 三个相邻采样合并为一段
        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).startTime()).isEqualTo(base);
        assertThat(merged.get(0).endTime()).isEqualTo(base + 15 * 60_000L);
        assertThat(merged.get(0).durationMs()).isEqualTo(15 * 60_000L);
    }

    @Test
    void mergeSegments_gapSplitsSegment() {
        long base = 1_700_000_000_000L;
        List<PlayerSampleSpec> samples = List.of(
                sample(base, "KU_a", "Alice", "wilson"),
                sample(base + 30 * 60_000L, "KU_a", "Alice", "wilson"));
        List<DstPlayerQueryService.GanttEntry> merged =
                DstPlayerQueryService.mergeSegments(samples, 5 * 60_000L);
        // 中间缺席 → 两段
        assertThat(merged).hasSize(2);
        assertThat(merged.get(0).endTime()).isEqualTo(base + 5 * 60_000L);
        assertThat(merged.get(1).startTime()).isEqualTo(base + 30 * 60_000L);
    }

    @Test
    void mergeSegments_multiplePlayersAndNicknameKept() {
        long base = 1_700_000_000_000L;
        PlayerSampleSpec both = sample(base, "KU_a", "Alice", "wilson");
        PlayerSampleSpec.PlayerEntry b = new PlayerSampleSpec.PlayerEntry();
        b.setUid("KU_b");
        b.setNickname("Bob");
        b.setPrefab("wx78");
        both.setPlayers(new ArrayList<>(both.getPlayers()));
        both.getPlayers().add(b);
        PlayerSampleSpec aLater = sample(base + 5 * 60_000L, "KU_a", "Alice", "wilson");

        List<DstPlayerQueryService.GanttEntry> merged =
                DstPlayerQueryService.mergeSegments(List.of(both, aLater), 5 * 60_000L);
        assertThat(merged).hasSize(2);
        assertThat(merged.stream().map(DstPlayerQueryService.GanttEntry::uid)).containsExactlyInAnyOrder("KU_a", "KU_b");
        assertThat(merged.get(0).nickname()).isEqualTo("Alice");
    }

    @Test
    void mergeSegments_emptySamplesYieldEmpty() {
        assertThat(DstPlayerQueryService.mergeSegments(List.of(), 5 * 60_000L)).isEmpty();
    }

    @Test
    void parseChatLines_sayWhisperSystemAndAnnouncement() {
        List<String> lines = List.of(
                "[12:00:01]: [Join Announcement] (KU_aaa1111) Alice joins the game",
                "[12:00:05]: [Say] (KU_aaa1111) Alice: hello world",
                "[12:00:10]: [Whisper] (KU_bbb2222) Bob: psst 秘密",
                "[12:00:15]: [Announcement] Server is restarting soon!");
        List<DstPlayerQueryService.ChatMessage> msgs =
                DstPlayerQueryService.parseChatLines(lines, null);
        assertThat(msgs).hasSize(4);
        // Join/Leave Announcement 无 "昵称: 内容" 冒号结构 → 与 DMP 一致按系统消息处理
        assertThat(msgs.get(0).type()).isEqualTo("Join Announcement");
        assertThat(msgs.get(0).uid()).isNull();
        assertThat(msgs.get(0).nickname()).isEqualTo("DST");
        assertThat(msgs.get(0).message()).isEqualTo("(KU_aaa1111) Alice joins the game");
        assertThat(msgs.get(1).type()).isEqualTo("Say");
        assertThat(msgs.get(2).type()).isEqualTo("Whisper");
        assertThat(msgs.get(2).message()).isEqualTo("psst 秘密");
        assertThat(msgs.get(3).nickname()).isEqualTo("DST"); // 系统公告无玩家结构
        assertThat(msgs.get(3).message()).isEqualTo("Server is restarting soon!");
    }

    @Test
    void parseChatLines_absoluteTimeWithDayCounter() {
        List<String> lines = List.of(
                "[23:55:00]: [Say] (KU_a) A: 晚安",
                "[00:05:00]: [Say] (KU_a) A: 早安"); // 时钟回退 → 跨天
        List<DstPlayerQueryService.ChatMessage> msgs =
                DstPlayerQueryService.parseChatLines(lines, "Sun Sep 6 23:50:00 2026");
        assertThat(msgs.get(0).absoluteTime()).isEqualTo("2026-09-06T23:55:00");
        assertThat(msgs.get(1).absoluteTime()).isEqualTo("2026-09-07T00:05:00");
    }

    @Test
    void parseChatLines_nonChatLinesSkipped() {
        List<String> lines = List.of("some random log line", "[12:00:00]: [Say] (KU_a) A: hi");
        List<DstPlayerQueryService.ChatMessage> msgs =
                DstPlayerQueryService.parseChatLines(lines, null);
        assertThat(msgs).hasSize(1);
    }
}
