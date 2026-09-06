package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.extension.PlayerSampleSpec;
import com.gameplatform.plugin.dst.extension.UidMapResource;
import com.gameplatform.plugin.dst.extension.UidMapSpec;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.service.DstInstanceSupport.DstEnv;
import com.gameplatform.plugin.extension.ExtensionClient;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 玩家域查询：甘特图区间展开/合并、统计序列、聊天解析、历史玩家搜索。
 *
 * <p>甘特图直译 DMP app/player/handler.go:53-178（采样展开 [ts, ts+interval)，
 * 同 UID 相邻区间合并）；聊天正则直译 dst/player.go:207/264（类型串含空格，
 * 勿用 \w+）；绝对时间 = server_log 头部 Current time 基准 + 跨天推断。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstPlayerQueryService {

    /** 聊天行：[HH:MM:SS]: [类型] 消息（类型含空格：Say/Whisper/Join Announcement/...） */
    private static final Pattern CHAT_LINE_RE = Pattern.compile("\\[([^\\]]+)]:\\s*\\[([^\\]]+)]\\s*(.*)");
    /** 玩家消息：(KU_xxx) 昵称: 内容（系统消息无此结构，昵称记 DST） */
    private static final Pattern CHAT_PLAYER_RE = Pattern.compile("\\(([^)]+)\\)\\s+([^:]+):\\s*(.+)");
    private static final Pattern SERVER_TIME_RE = Pattern.compile("Current time:\\s*(.+)");
    private static final DateTimeFormatter SERVER_TIME_FORMAT =
            DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy", Locale.ENGLISH);

    private final ExtensionClient extensionClient;
    private final DstPlayerSamplingEngine samplingEngine;
    private final DstConsoleService consoleService;
    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    // ========== 甘特图 ==========

    public record GanttEntry(String uid, String nickname, String prefab,
                             long startTime, long endTime, long durationMs) {
    }

    /**
     * 采样展开为在线区间并按 UID 合并相邻段（同 UID 上一区间结束 ≥ 本次开始即续段）。
     *
     * @param fromTs 起始（0 = 不限，默认窗口即保留期）
     */
    public List<GanttEntry> gantt(Long instanceId, long fromTs) {
        long intervalMs = samplingEngine.getConfig().getIntervalMinutes() * 60_000L;
        return mergeSegments(samplingEngine.listSamples(instanceId, fromTs, Integer.MAX_VALUE), intervalMs);
    }

    /**
     * 采样 → 区间（纯函数，单测直接覆盖）。
     * 合并规则：同 UID 上一区间结束 ≥ 本次开始即续段（相邻/重叠），否则新开一段。
     */
    static List<GanttEntry> mergeSegments(List<PlayerSampleSpec> samples, long intervalMs) {
        List<PlayerSampleSpec> sorted = new ArrayList<>(samples);
        sorted.sort(Comparator.comparingLong(PlayerSampleSpec::getTs));

        Map<String, List<GanttEntry>> byUid = new LinkedHashMap<>();
        Map<String, String> nicknames = new LinkedHashMap<>();
        Map<String, String> prefabs = new LinkedHashMap<>();
        for (PlayerSampleSpec sample : sorted) {
            if (sample.getPlayers() == null) {
                continue;
            }
            long start = sample.getTs();
            long end = start + intervalMs;
            for (PlayerSampleSpec.PlayerEntry p : sample.getPlayers()) {
                nicknames.putIfAbsent(p.getUid(), p.getNickname());
                prefabs.putIfAbsent(p.getUid(), p.getPrefab());
                List<GanttEntry> segs = byUid.computeIfAbsent(p.getUid(), k -> new ArrayList<>());
                if (!segs.isEmpty()) {
                    GanttEntry last = segs.get(segs.size() - 1);
                    if (last.endTime() >= start) {
                        long newEnd = Math.max(last.endTime(), end);
                        segs.set(segs.size() - 1, new GanttEntry(p.getUid(),
                                nicknames.get(p.getUid()), prefabs.get(p.getUid()),
                                last.startTime(), newEnd, newEnd - last.startTime()));
                        continue;
                    }
                }
                segs.add(new GanttEntry(p.getUid(), nicknames.get(p.getUid()),
                        prefabs.get(p.getUid()), start, end, end - start));
            }
        }
        List<GanttEntry> all = new ArrayList<>();
        byUid.values().forEach(all::addAll);
        all.sort(Comparator.comparingLong(GanttEntry::startTime));
        return all;
    }

    // ========== 统计 ==========

    public record StatPoint(long ts, int onlineCount) {
    }

    public record OnlineTimeEntry(String uid, String nickname, long onlineMs) {
    }

    public record StatisticsResult(List<StatPoint> countSeries, List<OnlineTimeEntry> onlineTime) {
    }

    /**
     * 人数序列（按粒度取最近样本）+ 在线时长排行（区间合并结果的时长汇总）。
     */
    public StatisticsResult statistics(Long instanceId, long fromTs, long granularityMinutes) {
        long granularityMs = Math.max(1, granularityMinutes) * 60_000L;
        List<PlayerSampleSpec> samples = samplingEngine.listSamples(instanceId, fromTs, Integer.MAX_VALUE);
        samples.sort(Comparator.comparingLong(PlayerSampleSpec::getTs));

        List<StatPoint> series = new ArrayList<>();
        Long bucketStart = null;
        int bucketCount = 0;
        for (PlayerSampleSpec sample : samples) {
            long bucket = sample.getTs() / granularityMs;
            if (bucketStart == null || bucket != bucketStart) {
                if (bucketStart != null) {
                    series.add(new StatPoint(bucketStart * granularityMs, bucketCount));
                }
                bucketStart = bucket;
                bucketCount = sample.getPlayers() == null ? 0 : sample.getPlayers().size();
            } else {
                bucketCount = Math.max(bucketCount, sample.getPlayers() == null ? 0 : sample.getPlayers().size());
            }
        }
        if (bucketStart != null) {
            series.add(new StatPoint(bucketStart * granularityMs, bucketCount));
        }

        Map<String, Long> onlineMs = new LinkedHashMap<>();
        for (GanttEntry e : mergeSegments(samples, granularityMs)) {
            onlineMs.merge(e.uid(), e.durationMs(), Long::sum);
        }
        List<OnlineTimeEntry> onlineTime = new ArrayList<>();
        Map<String, String> nicknames = new LinkedHashMap<>();
        for (PlayerSampleSpec sample : samples) {
            if (sample.getPlayers() != null) {
                for (PlayerSampleSpec.PlayerEntry p : sample.getPlayers()) {
                    nicknames.putIfAbsent(p.getUid(), p.getNickname());
                }
            }
        }
        onlineMs.forEach((uid, ms) -> onlineTime.add(new OnlineTimeEntry(uid, nicknames.getOrDefault(uid, uid), ms)));
        onlineTime.sort((a, b) -> Long.compare(b.onlineMs(), a.onlineMs()));
        return new StatisticsResult(series, onlineTime);
    }

    // ========== 聊天记录 ==========

    public record ChatMessage(String time, String type, String uid, String nickname,
                              String message, String absoluteTime) {
    }

    /**
     * 解析聊天记录：当前 server_chat_log.txt 尾部 N 行（容器内 tail，不整读大文件）；
     * 不足时从游戏滚动的 backup/server_chat_log/ 历史文件（按修改时间倒序）向前补。
     *
     * @param lines    需要的行数（1-500）
     * @param needTime 是否换算绝对时间（读 server_log 头部 Current time 基准）
     */
    public List<ChatMessage> chat(Long instanceId, int lines, boolean needTime) {
        DstEnv env = instanceSupport.resolveEnv(instanceId);
        int want = Math.min(Math.max(lines, 1), 500);
        List<String> raw = readChatLines(env, want);

        // 绝对时间带 day 计数器（支持多天日志，对齐 DMP player.go:283-290 逐行累计）
        String serverStartRaw = needTime ? readServerStartTime(env) : null;
        return parseChatLines(raw, serverStartRaw);
    }

    /**
     * 聊天行解析（纯函数，单测直接覆盖）。绝对时间 = 服务器启动基准 + day 计数
     * （聊天时钟相对前一行回退即跨天 +1，对齐 DMP 逐行累计语义）。
     */
    static List<ChatMessage> parseChatLines(List<String> raw, String serverStartRaw) {
        LocalDateTime serverStart = null;
        try {
            if (serverStartRaw != null) {
                serverStart = LocalDateTime.parse(serverStartRaw, SERVER_TIME_FORMAT);
            }
        } catch (Exception e) {
            serverStart = null;
        }

        List<ChatMessage> messages = new ArrayList<>();
        int dayOffset = 0;
        int prevSec = -1;
        for (String line : raw) {
            Matcher lineMatch = CHAT_LINE_RE.matcher(line);
            if (!lineMatch.find()) {
                continue;
            }
            String clock = lineMatch.group(1);
            String type = lineMatch.group(2);
            String rest = lineMatch.group(3);

            String uid = null;
            String nickname = "DST";
            String message = rest;
            Matcher player = CHAT_PLAYER_RE.matcher(rest);
            if (player.find()) {
                uid = player.group(1);
                nickname = player.group(2).strip();
                message = player.group(3);
            }

            String absolute = null;
            if (serverStart != null) {
                String[] parts = clock.split(":");
                if (parts.length == 3) {
                    try {
                        int sec = Integer.parseInt(parts[0]) * 3600
                                + Integer.parseInt(parts[1]) * 60 + Integer.parseInt(parts[2]);
                        if (prevSec >= 0 && sec < prevSec) {
                            dayOffset++;
                        }
                        prevSec = sec;
                        int baseSec = serverStart.getHour() * 3600
                                + serverStart.getMinute() * 60 + serverStart.getSecond();
                        long offset = dayOffset * 86400L + sec - baseSec;
                        if (offset < 0) {
                            offset += 86400L; // 首行早于启动基准（罕见），按当日处理
                        }
                        absolute = serverStart.plusSeconds(offset).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                    } catch (Exception ignore) {
                        // 时钟行异常按无绝对时间处理
                    }
                }
            }
            messages.add(new ChatMessage(clock, type.strip(), uid, nickname, message, absolute));
        }
        return messages;
    }

    /** 当前聊天日志尾部（容器内 tail，避免整读滚动大文件）；不足 N 行时用滚动历史补 */
    private List<String> readChatLines(DstEnv env, int want) {
        String currentPath = DstConstants.containerPath(
                DstConstants.chatLog(env.clusterName(), DstConstants.SHARD_MASTER));
        List<String> lines = new ArrayList<>();
        try {
            var result = consoleService.executeInContainer(env, "tail -n " + want + " " + quote(currentPath));
            if (result.isSuccess() && result.getOutput() != null) {
                for (String l : result.getOutput().split("\r?\n")) {
                    if (!l.isBlank()) {
                        lines.add(l);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("读取聊天日志失败: {}", e.getMessage());
        }
        if (lines.size() >= want) {
            return lines;
        }
        // 滚动历史：<cluster>/<Master>/backup/server_chat_log/（文件名排序倒序向前补）
        try {
            String historyDir = DstConstants.clusterDir(env.clusterName())
                    + "/" + DstConstants.SHARD_MASTER + "/backup/server_chat_log";
            if (instanceFileService.exists(env.instanceId(), historyDir)) {
                List<String> files = instanceFileService.listFiles(env.instanceId(), historyDir)
                        .stream().filter(f -> !f.isDirectory())
                        .map(f -> f.getName())
                        .sorted(Comparator.reverseOrder())
                        .toList();
                for (String file : files) {
                    String content = instanceFileService.readTextFile(env.instanceId(), historyDir + "/" + file);
                    List<String> historyLines = new ArrayList<>();
                    for (String l : content.split("\r?\n")) {
                        if (!l.isBlank()) {
                            historyLines.add(l);
                        }
                    }
                    lines.addAll(0, historyLines);
                    if (lines.size() >= want) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("读取滚动聊天历史失败: {}", e.getMessage());
        }
        return lines.size() > want ? lines.subList(lines.size() - want, lines.size()) : lines;
    }

    private static String quote(String s) {
        return DstConsoleService.shellQuote(s);
    }

    /** server_log 头部 Current time（容器内 head，避免整读大文件） */
    private String readServerStartTime(DstEnv env) {
        try {
            String logPath = DstConstants.containerPath(
                    DstConstants.serverLog(env.clusterName(), DstConstants.SHARD_MASTER));
            var result = consoleService.executeInContainer(env, "head -c 4000 " + quote(logPath));
            if (!result.isSuccess() || result.getOutput() == null) {
                return null;
            }
            Matcher m = SERVER_TIME_RE.matcher(result.getOutput());
            return m.find() ? m.group(1).strip() : null;
        } catch (Exception e) {
            log.debug("读取服务器启动时间失败: {}", e.getMessage());
            return null;
        }
    }

    // ========== 历史玩家 ==========

    /**
     * uid 映射搜索（uid/nickname 模糊匹配；instanceId 为空搜全量）。
     */
    public List<UidMapSpec> uidMap(Long instanceId, String q, int page, int size) {
        List<UidMapSpec> all = new ArrayList<>();
        for (UidMapResource r : extensionClient.listAll(UidMapResource.class)) {
            if (r.getSpec() == null) {
                continue;
            }
            UidMapSpec spec = r.getSpec();
            if (instanceId != null && !instanceId.equals(spec.getInstanceId())) {
                continue;
            }
            if (q != null && !q.isBlank()
                    && !spec.getUid().toLowerCase().contains(q.toLowerCase())
                    && !(spec.getNickname() != null && spec.getNickname().toLowerCase().contains(q.toLowerCase()))) {
                continue;
            }
            all.add(spec);
        }
        all.sort((a, b) -> Long.compare(b.getLastSeen(), a.getLastSeen()));
        int from = Math.max(0, (Math.max(page, 1) - 1) * Math.max(size, 1));
        if (from >= all.size()) {
            return List.of();
        }
        return all.subList(from, Math.min(all.size(), from + Math.max(size, 1)));
    }
}
