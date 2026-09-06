package com.gameplatform.plugin.dst.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 控制台注入输出 → 在线玩家列表解析（直译 DMP dst/world.go:380-399）。
 *
 * <p>注入的 Lua 按固定格式打印每个客户端：
 * {@code playerlist 99999999 [<i>] <uid> <-@dmp@-> <昵称> <-@dmp@-> <prefab>}。
 * 解析规则：
 * <ul>
 *   <li>仅接受 KU_ 前缀 uid（服务端自身条目天然排除，等价 DMP 的 [Host] 剔除）</li>
 *   <li>反向扫描到锚点 {@code playerlist 99999999 [0]} 为止——只取最新一个
 *       采样块，避免同日志窗口内混入更早的采样</li>
 *   <li>块内去重保序</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class OnlinePlayerLogParser {

    /** 注入用 Lua（直译 DMP world.go:380，经 DstConsoleService.shellQuote 后 send-keys） */
    public static final String CLIENT_TABLE_LUA =
            "for i, v in ipairs(TheNet:GetClientTable()) do "
                    + "print(string.format(\"playerlist %s [%d] %s <-@dmp@-> %s <-@dmp@-> %s\", "
                    + "99999999, i-1, v.userid, v.name, v.prefab)) end";

    /** 采样块起始锚（index 0 的条目必然存在——空列表时无 [0] 行，视为无在线玩家） */
    public static final String BLOCK_START_ANCHOR = "playerlist 99999999 [0]";

    private static final Pattern ENTRY_RE = Pattern.compile(
            "playerlist 99999999 \\[\\d+\\] (KU_.+) <-@dmp@-> (.*) <-@dmp@-> (.+)");

    private OnlinePlayerLogParser() {
    }

    /**
     * 从 server_log 尾部文本解析最新采样块的在线玩家。
     *
     * @param logTail tail 命令输出（多行）
     * @return 玩家列表（可能为空：无人在线或无输出）
     */
    public static List<PlayerEntry> parse(String logTail) {
        List<PlayerEntry> players = new ArrayList<>();
        if (logTail == null || logTail.isBlank()) {
            return players;
        }
        List<String> entryLines = extractNewestBlock(logTail);
        List<String> seenUids = new ArrayList<>();
        for (String line : entryLines) {
            Matcher m = ENTRY_RE.matcher(line);
            if (!m.find()) {
                continue;
            }
            String uid = m.group(1).strip();
            if (seenUids.contains(uid)) {
                continue;
            }
            seenUids.add(uid);
            PlayerEntry e = new PlayerEntry();
            e.uid = uid;
            e.nickname = m.group(2);
            e.prefab = m.group(3).strip();
            players.add(e);
        }
        return players;
    }

    /** 反向收集最新采样块的原始行（对齐 DMP 反向扫描至 [0] 锚点的语义） */
    private static List<String> extractNewestBlock(String logTail) {
        String[] lines = logTail.split("\n");
        List<String> block = new ArrayList<>();
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i];
            if (!line.contains("playerlist 99999999")) {
                continue;
            }
            block.add(0, line);
            if (line.contains(BLOCK_START_ANCHOR)) {
                break;
            }
        }
        return block;
    }

    /** 解析出的玩家条目 */
    public static class PlayerEntry {
        public String uid;
        public String nickname;
        public String prefab;
    }
}
