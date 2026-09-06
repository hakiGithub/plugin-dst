package com.gameplatform.plugin.dst.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Steam Workshop .acf 文本解析器（appworkshop_322330.acf），
 * 直译 DMP utils/acf.go 的 Node 树解析/合并/格式化逻辑。
 *
 * <p>用于工坊下载后将 steamcmd 产物 acf 中的 mod 条目合并进游戏 acf，
 * 让游戏识别手动下载的 UGC 内容（ADR-0005 / R6）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class AcfParser {

    /** 键/值引号内容字符集（对齐 DMP acf.go:81，含其保守字符集语义） */
    private static final Pattern QUOTED_RE = Pattern.compile("\"([A-Za-z0-9\\\\:\\-() ._]*)\"");

    private Node root;

    /** ACF 树节点 */
    public static class Node {
        private final String name;
        private Node parent;
        private final List<Node> children = new ArrayList<>();
        private final Map<String, String> list = new LinkedHashMap<>();

        Node(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        Map<String, String> getList() {
            return list;
        }
    }

    /** 解析 acf 文本内容。 */
    public static AcfParser parse(String content) {
        AcfParser parser = new AcfParser();
        parser.doParse(content == null ? List.of() : List.of(content.split("\n", -1)));
        return parser;
    }

    private void doParse(List<String> rawLines) {
        // 对齐 DMP normalize：去空白后再剥行首行尾的 '\' 与 't' 字符。
        // 这是 DMP acf.go:69 的原样直译——Go `strings.Trim(t, `\t`)` 的 cutset 是
        // 字面 '\' 和 't' 两个字符（疑似把转义 "\t" 误写成原始串），但对本格式的
        // 引号包裹行无实际影响，保留怪癖以求解析行为与 DMP 一致。
        List<String> lines = new ArrayList<>(rawLines.size());
        for (String raw : rawLines) {
            String t = raw.strip();
            int start = 0, end = t.length();
            while (start < end && (t.charAt(start) == '\\' || t.charAt(start) == 't')) {
                start++;
            }
            while (end > start && (t.charAt(end - 1) == '\\' || t.charAt(end - 1) == 't')) {
                end--;
            }
            lines.add(start >= end ? "" : t.substring(start, end));
        }

        int index = 0;
        int nodeLevel = 0;
        Node cursor = null;
        while (true) {
            if (index == lines.size()) {
                if (nodeLevel == 0) {
                    return;
                }
                throw new IllegalArgumentException("ACF 解析错误: 花括号数量不匹配");
            }
            String line = lines.get(index);
            index++;

            if (line.isEmpty()) {
                continue;
            }
            Matcher m = QUOTED_RE.matcher(line);
            if (m.find()) {
                List<String> matches = new ArrayList<>();
                matches.add(m.group());
                while (m.find()) {
                    matches.add(m.group());
                }
                if (matches.size() == 2) {
                    if (cursor == null) {
                        throw new IllegalArgumentException("ACF 解析错误: 键值对出现在根节点之前");
                    }
                    cursor.list.put(trimQuotes(matches.get(0)), trimQuotes(matches.get(1)));
                } else if (matches.size() == 1 && index < lines.size() && "{".equals(lines.get(index))) {
                    index++;
                    String tag = trimQuotes(matches.get(0));
                    if (nodeLevel == 0) {
                        root = new Node(tag);
                        cursor = root;
                    } else {
                        Node child = new Node(tag);
                        child.parent = cursor;
                        cursor.children.add(child);
                        cursor = child;
                    }
                    nodeLevel++;
                } else {
                    throw new IllegalArgumentException("ACF 解析错误: 非法行 \"" + line + "\"");
                }
            } else if ("}".equals(line)) {
                if (cursor != null && cursor.parent != null) {
                    cursor = cursor.parent;
                }
                nodeLevel--;
            } else {
                throw new IllegalArgumentException("ACF 解析错误: 非法行 \"" + line + "\"");
            }
        }
    }

    private static String trimQuotes(String quoted) {
        return quoted.substring(1, quoted.length() - 1);
    }

    private Node workshopItemsInstalled() {
        requireRoot();
        for (Node child : root.children) {
            if ("WorkshopItemsInstalled".equals(child.name)) {
                return child;
            }
        }
        return null;
    }

    private void requireRoot() {
        if (root == null || !"AppWorkshop".equals(root.name)) {
            throw new IllegalArgumentException("ACF 根节点不是 AppWorkshop");
        }
    }

    /** 取 WorkshopItemsInstalled 下指定 mod id 的节点（DMP GetWorkshopItemsInstalled） */
    public Node getWorkshopItemsInstalled(String id) {
        Node wsii = workshopItemsInstalled();
        if (wsii == null) {
            throw new IllegalArgumentException("ACF 缺少 WorkshopItemsInstalled");
        }
        for (Node child : wsii.children) {
            if (id.equals(child.name)) {
                return child;
            }
        }
        throw new IllegalArgumentException("WorkshopItemsInstalled 中未找到 mod " + id);
    }

    /** 合并 mod 节点：已存在则先删再加（DMP AddWorkshopItemsInstalled） */
    public void addWorkshopItemsInstalled(Node node) {
        Node wsii = workshopItemsInstalled();
        if (wsii == null) {
            throw new IllegalArgumentException("ACF 缺少 WorkshopItemsInstalled");
        }
        wsii.children.removeIf(child -> node.name.equals(child.name));
        wsii.children.add(node);
    }

    /**
     * 序列化回 acf 文本（仅支持 AppWorkshop 根，与游戏兼容的缩进格式，
     * 直译 DMP Format:226-277——不含 WorkshopItemMetadata 等其他子树，与 DMP 行为一致）。
     */
    public List<String> format() {
        List<String> out = new ArrayList<>();
        requireRoot();
        out.add("\"AppWorkshop\"");
        out.add("{");
        for (Map.Entry<String, String> e : root.list.entrySet()) {
            out.add("\t\"" + e.getKey() + "\"\t\t\"" + e.getValue() + "\"");
        }
        Node wsii = workshopItemsInstalled();
        if (wsii != null) {
            out.add("\t\"WorkshopItemsInstalled\"");
            out.add("\t{");
            for (Node mod : wsii.children) {
                out.add("\t\t\"" + mod.name + "\"");
                out.add("\t\t{");
                for (Map.Entry<String, String> e : mod.list.entrySet()) {
                    out.add("\t\t\t\"" + e.getKey() + "\"\t\t\"" + e.getValue() + "\"");
                }
                out.add("\t\t}");
            }
            out.add("\t}");
        }
        out.add("}");
        return out;
    }
}
