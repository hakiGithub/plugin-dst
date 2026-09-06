package com.gameplatform.plugin.dst.service;

import com.gameplatform.plugin.dst.dto.ModDTOs;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DstModService} Lua 解析/重生成单测（modinfo + modoverrides 往返）。
 */
class DstModServiceTest {

    private static final String MODINFO_LUA = """
            -- 测试 mod（含 i18n 函数调用，正则解析器处理不了的形态）
            name = "Test Mod"
            author = "tester"
            version = "1.0.0"
            api_version = 10
            dst_compatible = true

            configuration_options =
            {
                {
                    name = "spawn_mode",
                    label = ChooseTranslationTable({["zh"]="生成模式", ["en"]="Spawn mode"}),
                    hover = "选择生成方式",
                    options =
                    {
                        {description = "low", data = 1, hover = "低"},
                        {description = "high", data = 2.5, hover = "高"},
                        {description = "mixed", data = "mixed"},
                    },
                    default = 1,
                },
                {
                    name = "enable_extra",
                    label = "Enable extra",
                    options =
                    {
                        {description = "on", data = true},
                        {description = "off", data = false},
                    },
                    default = false,
                },
                {
                    name = "nested",
                    options = { {description = "d", data = {a = 1, list = {2, 3}}} },
                    default = {x = "y"},
                },
                { name = "" },
            }
            """;

    private static final String MODOVERRIDES_LUA = """
            return {
              ["workshop-1396615862"]={
                configuration_options={
                  ["my option"]=1.5,
                  mode="hard",
                  flags={a=true, b=false},
                },
                enabled=true
              },
              ["workshop-9999999"]={
                configuration_options={ },
                enabled=false
              },
              client_mods_disabled={
                configuration_options={ },
                enabled=true
              },
            }
            """;

    private final DstModService service = new DstModService(null, null);

    // ========== modinfo 解析（票据 01） ==========

    @Test
    void parseModInfo_extractsConfigurationOptions() {
        List<ModDTOs.ConfigurationOptionDTO> options = service.parseModInfo(MODINFO_LUA, "12345");
        assertThat(options).hasSize(3); // name 为空的条目被跳过

        ModDTOs.ConfigurationOptionDTO first = options.get(0);
        assertThat(first.getName()).isEqualTo("spawn_mode");
        assertThat(first.getLabel()).isEqualTo("生成模式"); // ChooseTranslationTable 走 zh
        assertThat(first.getHover()).isEqualTo("选择生成方式");
        assertThat(first.getDefaultValue()).isEqualTo(1.0);
        assertThat(first.getOptions()).hasSize(3);
        assertThat(first.getOptions().get(0).getData()).isEqualTo(1.0);
        assertThat(first.getOptions().get(1).getData()).isEqualTo(2.5);

        ModDTOs.ConfigurationOptionDTO second = options.get(1);
        assertThat(second.getDefaultValue()).isEqualTo(Boolean.FALSE);

        ModDTOs.ConfigurationOptionDTO third = options.get(2);
        assertThat(third.getDefaultValue()).isEqualTo(Map.of("x", "y"));
        assertThat(third.getOptions().get(0).getData())
                .isEqualTo(Map.of("a", 1.0, "list", List.of(2.0, 3.0)));
    }

    @Test
    void parseModInfo_maliciousThrows() {
        // 与 DMP 语义一致：损坏/被沙箱拦截的 modinfo 上抛（区别于"无配置项"的空列表）
        String malicious = "require(\"os\")\nos.execute(\"echo pwned\")\n"
                + "configuration_options = { {name=\"a\"} }";
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.parseModInfo(malicious, "12345"))
                .isInstanceOf(com.gameplatform.plugin.dst.exception.DstPluginException.class)
                .hasMessageContaining("解析 modinfo.lua 失败");
    }

    @Test
    void parseModInfo_localeConditionalAndFunctionDefault() {
        String lua = """
                local lang_ok = locale == "zh"
                configuration_options = {
                    {
                        name = "difficulty",
                        label = lang_ok and "难度" or "Difficulty",
                        options = {
                            {description = "easy", data = "e"},
                            {description = "hard", data = "h"},
                        },
                        default = "e",
                    },
                    {
                        name = "fn_default",
                        options = { {description = "one", data = 1} },
                        default = function() return 1 end,
                    },
                }
                """;
        List<ModDTOs.ConfigurationOptionDTO> options = service.parseModInfo(lua, "67890");
        assertThat(options).hasSize(2);
        assertThat(options.get(0).getLabel()).isEqualTo("难度");
        assertThat(options.get(1).getDefaultValue()).as("函数默认值转为 null").isNull();
    }

    @Test
    void parseModInfo_noConfigurationTableYieldsEmpty() {
        assertThat(service.parseModInfo("name = \"bare\"", "1")).isEmpty();
    }

    // ========== modoverrides 解析 / 确定性重生成（票据 02） ==========

    @Test
    void parseModOverrides_extractsEntriesAndValues() {
        Map<String, DstModService.ModEntry> mods = service.parseModOverrides(MODOVERRIDES_LUA);
        assertThat(mods).containsOnlyKeys("workshop-1396615862", "workshop-9999999", "client_mods_disabled");

        DstModService.ModEntry first = mods.get("workshop-1396615862");
        assertThat(first.isEnabled()).isTrue();
        assertThat(first.getConfigurationOptions())
                .containsEntry("my option", 1.5)
                .containsEntry("mode", "hard")
                .containsEntry("flags", Map.of("a", true, "b", false));
        assertThat(mods.get("workshop-9999999").isEnabled()).isFalse();
    }

    @Test
    void toLuaCode_deterministicAndRoundtripStable() {
        Map<String, DstModService.ModEntry> parsed = service.parseModOverrides(MODOVERRIDES_LUA);
        String generated1 = DstModService.toLuaCode(parsed);
        String generated2 = DstModService.toLuaCode(parsed);
        assertThat(generated2).isEqualTo(generated1); // 确定性

        // 往返：重生成 → 再解析 → 再生成，幂等
        Map<String, DstModService.ModEntry> reparsed = service.parseModOverrides(generated1);
        assertThat(DstModService.toLuaCode(reparsed)).isEqualTo(generated1);

        // 内容语义保留（键序重排为字典序）
        assertThat(reparsed.get("workshop-1396615862").getConfigurationOptions())
                .containsEntry("my option", 1.5)
                .containsEntry("mode", "hard");
        assertThat(reparsed.get("workshop-9999999").isEnabled()).isFalse();
        assertThat(reparsed).containsKey("client_mods_disabled");
        assertThat(generated1).contains("  [\"workshop-1396615862\"]={");
        assertThat(generated1).contains("      mode=\"hard\"");
        assertThat(generated1).doesNotContain(",\n    },\n    enabled=false\n  }\n}"); // 末项无逗号
    }

    @Test
    void toLuaCode_escapesAndFormatsKeys() {
        assertThat(DstModService.escapeLuaString("a\"b\\c\nd")).isEqualTo("a\\\"b\\\\c\\nd");

        assertThat(DstModService.formatLuaKey("valid_key")).isEqualTo("valid_key");
        assertThat(DstModService.formatLuaKey("my option")).isEqualTo("[\"my option\"]");
        assertThat(DstModService.formatLuaKey("123")).isEqualTo("[\"123\"]");
        assertThat(DstModService.formatLuaKey("")).isEqualTo("[\"\"]");
        assertThat(DstModService.formatLuaValue("he\"llo")).isEqualTo("\"he\\\"llo\"");
        assertThat(DstModService.formatLuaValue(3)).isEqualTo("3");
        assertThat(DstModService.formatLuaValue(2.5)).isEqualTo("2.5");
        assertThat(DstModService.formatLuaValue(Boolean.TRUE)).isEqualTo("true");
        assertThat(DstModService.formatLuaValue(null)).isEqualTo("nil");
        assertThat(DstModService.formatLuaValue(List.of(1, "a"))).isEqualTo("{1,\"a\"}");
        assertThat(DstModService.formatLuaValue(Map.of("k", 1))).isEqualTo("{k=1}");
        assertThat(DstModService.formatLuaValue(Map.of("bad key", 1))).isEqualTo("{[\"bad key\"]=1}");
        assertThat(DstModService.isValidLuaIdentifier("ok_1")).isTrue();
        assertThat(DstModService.isValidLuaIdentifier("bad key")).isFalse();
        assertThat(DstModService.isValidLuaIdentifier("")).isFalse();
    }

    @Test
    void parseModOverrides_blankYieldsEmpty() {
        assertThat(service.parseModOverrides(null)).isEmpty();
        assertThat(service.parseModOverrides("  ")).isEmpty();
    }

    @Test
    void parseModOverrides_corruptedContentThrowsBusinessException() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        service.parseModOverrides("return { broken"))
                .isInstanceOf(com.gameplatform.plugin.dst.exception.DstPluginException.class);
    }
}
