package com.gameplatform.plugin.dst.util;

import com.gameplatform.plugin.dst.exception.DstPluginException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 INI 读写（针对 DST 的 cluster.ini / server.ini）。
 *
 * <p>设计取舍（ADR-0003：文件为事实源）：
 * <ul>
 *   <li>解析为有序 Map（保留节与键的顺序、保留未知键），写回时不丢用户手改内容</li>
 *   <li>不支持注释保留——DST 自身重写这些文件时也不保留注释，社区接受此行为</li>
 *   <li>节外裸键归入空节名 ""（DST 文件均为 [SECTION] 规范格式，此为兜底）</li>
 * </ul>
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class IniFile {

    private final Map<String, Map<String, String>> sections = new LinkedHashMap<>();

    private IniFile() {
    }

    public static IniFile parse(String content) {
        IniFile ini = new IniFile();
        if (content == null || content.isBlank()) {
            return ini;
        }
        String current = "";
        for (String rawLine : content.split("\r?\n")) {
            String line = rawLine.strip();
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                current = line.substring(1, line.length() - 1).strip();
                ini.sections.putIfAbsent(current, new LinkedHashMap<>());
            } else {
                int eq = line.indexOf('=');
                String key = eq >= 0 ? line.substring(0, eq).strip() : line;
                String value = eq >= 0 ? line.substring(eq + 1).strip() : "";
                ini.sections.computeIfAbsent(current, k -> new LinkedHashMap<>()).put(key, value);
            }
        }
        return ini;
    }

    /** 渲染为 INI 文本（\n 换行，DST 服务器为 Linux） */
    public String render() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<String, String>> section : sections.entrySet()) {
            if (!section.getKey().isEmpty()) {
                sb.append('[').append(section.getKey()).append("]\n");
            }
            for (Map.Entry<String, String> entry : section.getValue().entrySet()) {
                sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    public Map<String, Map<String, String>> asMap() {
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        sections.forEach((k, v) -> copy.put(k, new LinkedHashMap<>(v)));
        return copy;
    }

    /** 用提交的节/键覆盖（合并语义：未知节键保留，已知键更新，新键追加） */
    public static String mergeAndRender(String currentContent, Map<String, Map<String, String>> update) {
        if (update == null) {
            throw new DstPluginException(DstPluginException.FILE, "配置内容不能为空");
        }
        for (Map.Entry<String, Map<String, String>> e : update.entrySet()) {
            if (e.getKey() == null) {
                throw new DstPluginException(DstPluginException.FILE, "配置节名不能为空");
            }
            if (e.getValue() != null) {
                for (String key : e.getValue().keySet()) {
                    if (key == null || key.isBlank() || key.contains("=") || key.contains("[")) {
                        throw new DstPluginException(DstPluginException.FILE, "非法配置键名: " + key);
                    }
                }
            }
        }
        IniFile ini = IniFile.parse(currentContent);
        for (Map.Entry<String, Map<String, String>> section : update.entrySet()) {
            Map<String, String> target = ini.sections.computeIfAbsent(section.getKey().strip(),
                    k -> new LinkedHashMap<>());
            if (section.getValue() != null) {
                section.getValue().forEach((k, v) -> target.put(k.strip(), v == null ? "" : v.strip()));
            }
        }
        return ini.render();
    }

    /** 提供默认 cluster.ini 初始内容（首次保存时文件不存在则创建） */
    public static String defaultClusterIni() {
        return """
                [GAMEPLAY]
                game_mode = survival
                max_players = 6
                pvp = false
                pause_when_empty = true

                [NETWORK]
                cluster_description =
                cluster_name =
                cluster_intention = cooperative
                cluster_language = zh
                cluster_password =

                [MISC]
                console_enabled = true
                max_snapshots = 6

                [SHARD]
                shards_enabled = true
                bind_ip = 127.0.0.1
                master_ip = 127.0.0.1
                master_port = 10889
                cluster_key = dst
                """;
    }

    /** 提供默认分片 server.ini（is_master 区分地面/洞穴） */
    public static String defaultServerIni(boolean master) {
        List<String> lines = new ArrayList<>();
        lines.add("[NETWORK]");
        lines.add("server_port = " + (master ? "10999" : "10998"));
        lines.add("");
        lines.add("[SHARD]");
        lines.add("is_master = " + (master ? "true" : "false"));
        lines.add("name = " + (master ? "Master" : "Caves"));
        lines.add("id = " + (master ? "1" : "2"));
        lines.add("");
        return String.join("\n", lines);
    }
}
