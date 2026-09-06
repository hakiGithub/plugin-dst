package com.gameplatform.plugin.dst.util;

import org.junit.jupiter.api.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaValue;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ModLuaSandbox} 单测：白名单拦截、stub 注入、Lua 值转换。
 */
class ModLuaSandboxTest {

    private static Globals sandbox(String folderName) {
        return ModLuaSandbox.create("zh", folderName);
    }

    @Test
    void run_returnsChunkValue() {
        LuaValue result = ModLuaSandbox.run(sandbox(""), "return {a = 1, b = \"x\"}", "t");
        assertThat(result.get("a").todouble()).isEqualTo(1.0);
        assertThat(result.get("b").tojstring()).isEqualTo("x");
    }

    @Test
    void sandbox_blocksDangerousGlobals() {
        Globals g = sandbox("");
        // 库表未加载
        assertThat(ModLuaSandbox.run(g, "return type(os)", "t").tojstring()).isEqualTo("nil");
        assertThat(ModLuaSandbox.run(g, "return type(io)", "t").tojstring()).isEqualTo("nil");
        assertThat(ModLuaSandbox.run(g, "return type(require)", "t").tojstring()).isEqualTo("nil");
        assertThat(ModLuaSandbox.run(g, "return type(package)", "t").tojstring()).isEqualTo("nil");
        // base 库危险函数被置 nil
        for (String name : new String[]{"dofile", "loadfile", "load", "loadstring",
                "module", "setfenv", "getfenv", "newproxy", "collectgarbage"}) {
            assertThat(ModLuaSandbox.run(g, "return type(" + name + ")", "t").tojstring())
                    .as(name).isEqualTo("nil");
        }
    }

    @Test
    void sandbox_maliciousCallsFail() {
        Globals g = sandbox("");
        assertThatThrownBy(() -> ModLuaSandbox.run(g, "require(\"os\")", "t"))
                .isInstanceOf(LuaError.class);
        assertThatThrownBy(() -> ModLuaSandbox.run(g, "os.execute(\"echo pwned\")", "t"))
                .isInstanceOf(LuaError.class);
        assertThatThrownBy(() -> ModLuaSandbox.run(g, "io.open(\"/etc/passwd\")", "t"))
                .isInstanceOf(LuaError.class);
        assertThatThrownBy(() -> ModLuaSandbox.run(g, "load(\"return 1\")()", "t"))
                .isInstanceOf(LuaError.class);
    }

    @Test
    void stubs_localeFolderNameAndTranslation() {
        Globals g = sandbox("workshop-12345");
        assertThat(ModLuaSandbox.run(g, "return locale", "t").tojstring()).isEqualTo("zh");
        assertThat(ModLuaSandbox.run(g, "return folder_name", "t").tojstring()).isEqualTo("workshop-12345");
        assertThat(ModLuaSandbox.run(g, "return ChooseTranslationTable({[\"zh\"]=\"中\", [\"en\"]=\"E\"})", "t")
                .tojstring()).isEqualTo("中");
        // 无对应语言时回退第一个元素
        assertThat(ModLuaSandbox.run(g, "return ChooseTranslationTable({\"first\"})", "t")
                .tojstring()).isEqualTo("first");
    }

    @Test
    void convertLuaValue_primitivesAndNull() {
        assertThat(ModLuaSandbox.convertLuaValue(LuaValue.valueOf(true))).isEqualTo(Boolean.TRUE);
        assertThat(ModLuaSandbox.convertLuaValue(LuaValue.valueOf(2.5))).isEqualTo(2.5);
        assertThat(ModLuaSandbox.convertLuaValue(LuaValue.valueOf("s"))).isEqualTo("s");
        assertThat(ModLuaSandbox.convertLuaValue(LuaValue.NIL)).isNull();
        LuaValue fn = new org.luaj.vm2.lib.ZeroArgFunction() {
            @Override
            public LuaValue call() {
                return LuaValue.NIL;
            }
        };
        assertThat(ModLuaSandbox.convertLuaValue(fn)).as("function 转换为 null").isNull();
    }

    @Test
    void convertLuaValue_arrayVsDict() {
        Globals g = sandbox("");
        // 数组：1 起连续整数键
        Object array = ModLuaSandbox.convertLuaValue(
                ModLuaSandbox.run(g, "return {2, 3, \"x\"}", "t"));
        assertThat(array).isEqualTo(List.of(2.0, 3.0, "x"));

        // 字典：非数字键
        Object dict = ModLuaSandbox.convertLuaValue(
                ModLuaSandbox.run(g, "return {a = true, b = {2, 3}}", "t"));
        assertThat(dict).isEqualTo(Map.of("a", true, "b", List.of(2.0, 3.0)));

        // 缺口整数键：视为字典
        Object gapped = ModLuaSandbox.convertLuaValue(
                ModLuaSandbox.run(g, "return {[1]=\"a\", [3]=\"b\"}", "t"));
        assertThat(gapped).isEqualTo(Map.of("1", "a", "3", "b"));
    }
}
