package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.DstConstants;
import com.gameplatform.plugin.dst.dto.ModDTOs;
import com.gameplatform.plugin.dst.exception.DstPluginException;
import com.gameplatform.plugin.dst.util.ModLuaSandbox;
import com.gameplatform.plugin.service.InstanceFileService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * DST Mod 管理（ADR-0005）：modinfo.lua / modoverrides.lua 的 LuaJ 解析与确定性重生成。
 *
 * <p>modoverrides.lua 解析用沙箱执行整段 Lua（正则解析已退役），
 * 保存时按排序键确定性重生成整个文件（直译 DMP ModORParser + ToLuaCode）。
 * modinfo.lua 解析提取 configuration_options 结构，供逐项配置表单
 * （直译 DMP ModInfoParser，注入 locale/folder_name/ChooseTranslationTable stub）。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DstModService {

    /** modinfo i18n 语言（对齐 DMP normalizeModLanguage 默认 zh） */
    private static final String LANG = "zh";

    private final DstInstanceSupport instanceSupport;
    private final InstanceFileService instanceFileService;

    /**
     * modoverrides.lua 的单个 mod 条目。
     */
    @Data
    public static class ModEntry {
        /** modoverrides.lua 的原始键（workshop-<id> 或特殊键 client_mods_disabled） */
        private String key;
        private boolean enabled;
        /** configuration_options 值表（Lua 值转换后的 JSON 兼容结构） */
        private Map<String, Object> configurationOptions = new LinkedHashMap<>();
        /** Steam 创意工坊标题（懒查询填充，可能为 null） */
        private String title;
    }

    // ========== modoverrides.lua 读写 ==========

    /**
     * 读取分片 mod 列表（含非 workshop- 特殊键，保存时原样保留）。
     *
     * @param shard master / caves
     */
    public List<ModEntry> listMods(Long instanceId, String shard) {
        String path = modOverridesPath(instanceId, shard);
        String content;
        try {
            content = instanceFileService.exists(instanceId, path)
                    ? instanceFileService.readTextFile(instanceId, path) : "";
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE, "读取 modoverrides.lua 失败: " + e.getMessage(), e);
        }
        Map<String, ModEntry> mods = parseModOverrides(content);
        List<ModEntry> result = new ArrayList<>(mods.values());
        result.sort((a, b) -> a.getKey().compareTo(b.getKey()));
        return result;
    }

    /**
     * 保存 mod 列表（确定性重生成 modoverrides.lua）。
     * 前端传回的整表即最终状态——批量删除 = 传回剔除后的列表。
     */
    public void saveMods(Long instanceId, String shard, List<ModEntry> mods) {
        Map<String, ModEntry> collection = new LinkedHashMap<>();
        if (mods != null) {
            for (ModEntry mod : mods) {
                String key = mod.getKey() == null ? "" : mod.getKey().strip();
                if (key.isEmpty()) {
                    throw new DstPluginException(DstPluginException.FILE, "mod 条目 key 不能为空");
                }
                // 仅校验 workshop- 键的 ID 形态；其他键（如 client_mods_disabled）原样保留，
                // 保证手改文件解析→保存的往返无损
                if (key.startsWith("workshop-") && !key.substring("workshop-".length()).matches("\\d+")) {
                    throw new DstPluginException(DstPluginException.FILE, "无效的 workshop 键: " + key);
                }
                mod.setKey(key);
                collection.put(key, mod);
            }
        }
        String lua = toLuaCode(collection);
        instanceFileService.writeTextFile(instanceId, modOverridesPath(instanceId, shard), lua + "\n");
        log.info("DST modoverrides 已保存: instanceId={}, shard={}, count={}",
                instanceId, shard, collection.size());
    }

    /**
     * 保存单个 mod 的 configuration_options（整体替换该 mod 的值表并确保启用，
     * 对齐 DMP ModConfigureOptionsValuesChange）。
     */
    public void saveModConfig(Long instanceId, String shard, String modId, Map<String, Object> values) {
        validateModId(modId);
        Map<String, ModEntry> collection = parseModOverrides(readModOverrides(instanceId, shard));
        String key = "workshop-" + modId;
        ModEntry entry = collection.computeIfAbsent(key, k -> {
            ModEntry e = new ModEntry();
            e.setKey(k);
            return e;
        });
        entry.setEnabled(true);
        entry.setConfigurationOptions(values == null ? new LinkedHashMap<>() : values);
        String lua = toLuaCode(collection);
        instanceFileService.writeTextFile(instanceId, modOverridesPath(instanceId, shard), lua + "\n");
        log.info("DST mod 配置已保存: instanceId={}, shard={}, mod={}", instanceId, shard, modId);
    }

    // ========== modinfo.lua 解析 ==========

    /**
     * 解析已下载 mod 的 configuration_options 结构（逐项配置表单数据源）。
     *
     * <p>候选路径：各分片 UGC 目录（ugc_mods/&lt;cluster&gt;/&lt;shard&gt;/content/322330/&lt;id&gt;）
     * 优先，其次非 UGC 本地目录（mods/workshop-&lt;id&gt;）——对齐 DMP dst/mod.go:411-447。
     *
     * @return 配置项列表；mod 无配置项返回空列表；mod 未下载抛业务异常
     */
    public List<ModDTOs.ConfigurationOptionDTO> getModInfo(Long instanceId, String shard, String modId) {
        validateModId(modId);
        String clusterName = instanceSupport.resolveEnv(instanceId).clusterName();
        String shardDir = shardDirOf(shard);
        String otherShard = DstConstants.SHARD_MASTER.equals(shardDir)
                ? DstConstants.SHARD_CAVES : DstConstants.SHARD_MASTER;
        List<String> candidates = List.of(
                DstConstants.ugcModDir(clusterName, shardDir, modId) + "/modinfo.lua",
                DstConstants.ugcModDir(clusterName, otherShard, modId) + "/modinfo.lua",
                DstConstants.localModsDir(modId) + "/modinfo.lua");

        String content = null;
        for (String path : candidates) {
            try {
                if (instanceFileService.exists(instanceId, path)) {
                    content = instanceFileService.readTextFile(instanceId, path);
                    break;
                }
            } catch (Exception e) {
                log.debug("读取 modinfo 候选路径失败: path={}, {}", path, e.getMessage());
            }
        }
        if (content == null) {
            throw new DstPluginException(DstPluginException.FILE,
                    "未找到 mod " + modId + " 的 modinfo.lua（mod 可能尚未下载）");
        }
        return parseModInfo(content, modId);
    }

    /**
     * 解析 modinfo.lua 内容（直译 DMP ModInfoParser.Parse）。
     *
     * @throws DstPluginException 解析失败（含沙箱拦截语句/语法错误）——损坏的 modinfo
     *                            与「无配置项」语义不同，不静默吞掉
     */
    public List<ModDTOs.ConfigurationOptionDTO> parseModInfo(String modInfoLua, String modId) {
        try {
            Globals globals = ModLuaSandbox.create(LANG, "workshop-" + modId);
            ModLuaSandbox.run(globals, modInfoLua, "modinfo");
            LuaValue configOptions = globals.get("configuration_options");
            if (!configOptions.istable()) {
                log.warn("modinfo.lua 无 configuration_options 表，返回空配置: mod={}", modId);
                return List.of();
            }
            return parseConfigurationOptionsTable((LuaTable) configOptions);
        } catch (DstPluginException e) {
            throw e;
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE,
                    "解析 modinfo.lua 失败（mod " + modId + "，可能含沙箱拦截语句或语法错误）: " + e.getMessage(), e);
        }
    }

    private List<ModDTOs.ConfigurationOptionDTO> parseConfigurationOptionsTable(LuaTable table) {
        List<ModDTOs.ConfigurationOptionDTO> options = new ArrayList<>();
        LuaValue k = LuaValue.NIL;
        while (true) {
            LuaValue next = table.next(k).arg1();
            if (next.isnil()) {
                break;
            }
            k = next;
            LuaValue v = table.get(k);
            if (!v.istable()) {
                continue;
            }
            ModDTOs.ConfigurationOptionDTO option = new ModDTOs.ConfigurationOptionDTO();
            LuaValue entry = v;
            option.setName(strOrEmpty(entry.get("name")));
            option.setLabel(strOrEmpty(entry.get("label")));
            option.setHover(strOrEmpty(entry.get("hover")));
            option.setDefaultValue(ModLuaSandbox.convertLuaValue(entry.get("default")));
            LuaValue opts = entry.get("options");
            if (opts.istable()) {
                List<ModDTOs.OptionDTO> optList = new ArrayList<>();
                LuaValue ok = LuaValue.NIL;
                LuaTable optsTable = (LuaTable) opts;
                while (true) {
                    LuaValue optNext = optsTable.next(ok).arg1();
                    if (optNext.isnil()) {
                        break;
                    }
                    ok = optNext;
                    LuaValue ov = optsTable.get(ok);
                    if (!ov.istable()) {
                        continue;
                    }
                    ModDTOs.OptionDTO o = new ModDTOs.OptionDTO();
                    o.setDescription(strOrEmpty(ov.get("description")));
                    o.setData(ModLuaSandbox.convertLuaValue(ov.get("data")));
                    o.setHover(strOrEmpty(ov.get("hover")));
                    optList.add(o);
                }
                option.setOptions(optList);
            }
            if (!option.getName().isEmpty()) {
                if (option.getLabel() == null || option.getLabel().isEmpty()) {
                    option.setLabel(option.getName());
                }
                options.add(option);
            }
        }
        return options;
    }

    private static String strOrEmpty(LuaValue v) {
        return v == null || v.isnil() ? "" : v.tojstring();
    }

    // ========== modoverrides 解析 / 重生成（直译 DMP ModORParser / ToLuaCode） ==========

    /**
     * 沙箱解析 modoverrides.lua 内容 → 有序 mod 集合。
     *
     * @throws DstPluginException 解析失败（手改损坏或含沙箱拦截语句）
     */
    public Map<String, ModEntry> parseModOverrides(String content) {
        Map<String, ModEntry> mods = new LinkedHashMap<>();
        if (content == null || content.isBlank()) {
            return mods;
        }
        try {
            Globals globals = ModLuaSandbox.create(LANG, "");
            LuaValue result = ModLuaSandbox.run(globals, content, "modoverrides");
            if (!result.istable()) {
                return mods;
            }
            LuaTable table = (LuaTable) result;
            LuaValue k = LuaValue.NIL;
            while (true) {
                LuaValue next = table.next(k).arg1();
                if (next.isnil()) {
                    break;
                }
                k = next;
                LuaValue v = table.get(k);
                if (!v.istable()) {
                    continue;
                }
                ModEntry entry = new ModEntry();
                entry.setKey(k.tojstring());
                LuaValue enabled = v.get("enabled");
                entry.setEnabled(enabled.isboolean() && enabled.toboolean());
                LuaValue configOptions = v.get("configuration_options");
                if (configOptions.istable()) {
                    Object converted = ModLuaSandbox.convertLuaValue(configOptions);
                    if (converted instanceof Map<?, ?> map) {
                        Map<String, Object> values = new LinkedHashMap<>();
                        map.forEach((key, value) -> values.put(String.valueOf(key), value));
                        entry.setConfigurationOptions(values);
                    }
                }
                mods.put(entry.getKey(), entry);
            }
            return mods;
        } catch (Exception e) {
            throw new DstPluginException(DstPluginException.FILE,
                    "解析 modoverrides.lua 失败（文件可能被手改损坏或含沙箱拦截语句）: " + e.getMessage(), e);
        }
    }

    /**
     * 确定性重生成 modoverrides.lua（直译 DMP ToLuaCode：键排序、
     * escapeLuaString 防注入、client_mods_disabled 特例）。
     */
    public static String toLuaCode(Map<String, ModEntry> mods) {
        StringBuilder builder = new StringBuilder("return {\n");
        List<String> keys = new ArrayList<>(mods.keySet());
        keys.sort(String::compareTo);
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            ModEntry entry = mods.get(key);
            if ("client_mods_disabled".equals(key)) {
                builder.append("  client_mods_disabled={\n");
            } else {
                builder.append("  [\"").append(key).append("\"]={\n");
            }
            builder.append("    configuration_options={\n");
            Map<String, Object> options = entry.getConfigurationOptions() == null
                    ? Map.of() : entry.getConfigurationOptions();
            Map<String, Object> sorted = new TreeMap<>(options);
            List<String> optionKeys = new ArrayList<>(sorted.keySet());
            for (int j = 0; j < optionKeys.size(); j++) {
                String optionKey = optionKeys.get(j);
                builder.append("      ").append(formatLuaKey(optionKey)).append("=")
                        .append(formatLuaValue(sorted.get(optionKey)));
                builder.append(j == optionKeys.size() - 1 ? "\n" : ",\n");
            }
            builder.append("    },\n");
            builder.append("    enabled=").append(entry.isEnabled()).append('\n');
            builder.append(i == keys.size() - 1 ? "  }\n" : "  },\n");
        }
        builder.append("}");
        return builder.toString();
    }

    /** Lua 字符串转义防注入（直译 DMP escapeLuaString） */
    public static String escapeLuaString(String s) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> builder.append("\\\\");
                case '"' -> builder.append("\\\"");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                case '\u0007' -> builder.append("\\a");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                case '\u000B' -> builder.append("\\v");
                default -> builder.append(c);
            }
        }
        return builder.toString();
    }

    /** Java 值 → Lua 值字面量（直译 DMP formatLuaValue，数值兼容 JSON 的 int/long） */
    public static String formatLuaValue(Object value) {
        if (value instanceof Boolean b) {
            return String.valueOf(b);
        }
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 9.007199254740992E15) {
                return String.valueOf((long) d);
            }
            return Double.toString(d);
        }
        if (value instanceof String s) {
            return "\"" + escapeLuaString(s) + "\"";
        }
        if (value instanceof List<?> list) {
            StringBuilder b = new StringBuilder("{");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    b.append(",");
                }
                b.append(formatLuaValue(list.get(i)));
            }
            return b.append("}").toString();
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder b = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) {
                    b.append(",");
                }
                // 复用 formatLuaKey：空串/数字开头等非标识符键统一走 ["..."] 包裹
                b.append(formatLuaKey(String.valueOf(e.getKey())))
                        .append("=").append(formatLuaValue(e.getValue()));
                first = false;
            }
            return b.append("}").toString();
        }
        if (value == null) {
            return "nil";
        }
        return "\"" + escapeLuaString(String.valueOf(value)) + "\"";
    }

    /** 配置键格式化：合法 Lua 标识符原样，否则 ["..."] 包裹（直译 DMP formatLuaKey） */
    public static String formatLuaKey(String s) {
        if (s.isEmpty()) {
            return("[\"\"]");
        }
        if (s.charAt(0) >= '0' && s.charAt(0) <= '9') {
            return "[\"" + escapeLuaString(s) + "\"]";
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_')) {
                return "[\"" + escapeLuaString(s) + "\"]";
            }
        }
        return s;
    }

    /** 合法 Lua 标识符（仅 ASCII，直译 DMP isValidLuaIdentifier） */
    public static boolean isValidLuaIdentifier(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        char first = s.charAt(0);
        if (!((first >= 'a' && first <= 'z') || (first >= 'A' && first <= 'Z') || first == '_')) {
            return false;
        }
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }

    // ========== 内部 ==========

    private String readModOverrides(Long instanceId, String shard) {
        String path = modOverridesPath(instanceId, shard);
        return instanceFileService.exists(instanceId, path)
                ? instanceFileService.readTextFile(instanceId, path) : "";
    }

    private String modOverridesPath(Long instanceId, String shard) {
        return DstConstants.clusterDir(instanceSupport.resolveEnv(instanceId).clusterName())
                + "/" + shardDirOf(shard) + "/modoverrides.lua";
    }

    /** 分片标识 → 目录名（非法值抛插件业务异常，保持 FILE 错误分类接缝） */
    private static String shardDirOf(String shard) {
        try {
            return DstConstants.shardDir(shard);
        } catch (IllegalArgumentException e) {
            throw new DstPluginException(DstPluginException.FILE, e.getMessage());
        }
    }

    private static void validateModId(String modId) {
        if (modId == null || !modId.strip().matches("\\d+")) {
            throw new DstPluginException(DstPluginException.FILE, "无效的创意工坊 ID: " + modId);
        }
    }
}
