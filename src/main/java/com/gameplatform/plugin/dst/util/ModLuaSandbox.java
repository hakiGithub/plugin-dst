package com.gameplatform.plugin.dst.util;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.PackageLib;
import org.luaj.vm2.lib.StringLib;
import org.luaj.vm2.lib.TableLib;
import org.luaj.vm2.lib.jse.JseBaseLib;
import org.luaj.vm2.lib.jse.JseMathLib;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * mod Lua 沙箱（ADR-0005）：LuaJ 纯 JVM Lua 解释器的白名单封装，
 * 直译 DMP utils/safeLua.go（gopher-lua SkipOpenLibs + 安全库白名单）。
 *
 * <p>只加载 base/table/string/math 四个库；禁用可触达文件系统或解释器
 * 状态的危险函数；os/io/package 库不加载（require 天然不可用）。
 * 执行的是创意工坊第三方作者写的 Lua，此白名单是唯一安全边界。
 *
 * @author GamePlatform
 * @version 1.0.0
 */
public final class ModLuaSandbox {

    /** base 库中需要移除的危险全局函数（对齐 DMP safeLua.go:33-39） */
    private static final String[] DANGEROUS_GLOBALS = {
            "dofile", "loadfile", "load", "loadstring",
            "require", "module", "setfenv", "getfenv", "newproxy",
            "collectgarbage"
    };

    private ModLuaSandbox() {
    }

    /**
     * 创建沙箱 Lua 状态并注入 mod 解析所需的全局 stub。
     *
     * @param lang       语言（如 zh / en），注入为全局 {@code locale}
     * @param folderName mod 目录名（如 workshop-12345），注入为全局 {@code folder_name}
     */
    public static Globals create(String lang, String folderName) {
        Globals globals = new Globals();
        globals.load(new JseBaseLib());
        // luaj 的 TableLib/StringLib 安装时会写 package.loaded，需先加载 PackageLib，
        // 装完即移除 package 与 require（与 DMP 不加载 package 语义对齐）
        globals.load(new PackageLib());
        globals.load(new TableLib());
        globals.load(new StringLib());
        globals.load(new JseMathLib());
        // 装配标准 Lua 文本编译器（裸 Globals 无 compiler，load 会报 "No compiler"）
        LuaC.install(globals);
        for (String name : DANGEROUS_GLOBALS) {
            globals.set(name, LuaValue.NIL);
        }
        globals.set("package", LuaValue.NIL);
        globals.set("locale", LuaValue.valueOf(lang));
        globals.set("folder_name", LuaValue.valueOf(folderName));
        // Insight 等 i18n mod 依赖 ChooseTranslationTable 取本地化文本（DMP ModInfoParser:132-141）
        globals.set("ChooseTranslationTable", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue tbl) {
                LuaValue localized = tbl.get(lang);
                return localized.isnil() ? tbl.get(1) : localized;
            }
        });
        return globals;
    }

    /**
     * 编译并执行 Lua 源码。
     *
     * @return chunk 的第一个返回值（modoverrides.lua 的表；modinfo.lua 无返回值为 nil）
     * @throws org.luaj.vm2.LuaError 语法或执行错误（含沙箱拦截，如 require/os 调用）
     */
    public static LuaValue run(Globals globals, String luaContent, String chunkName) {
        LuaValue chunk = globals.load(luaContent, chunkName);
        return chunk.call();
    }

    // ========== Lua 值 → Java 值转换（合并 DMP 两处 convertLuaValue 的等价语义） ==========

    /**
     * Lua 值转 Java 值：bool→Boolean、number→Double、string→String、
     * table→数组（1 起连续整数键）List 或字典 Map、函数/其他→null。
     */
    public static Object convertLuaValue(LuaValue lv) {
        if (lv == null || lv.isnil()) {
            return null;
        }
        if (lv.isboolean()) {
            return lv.toboolean();
        }
        if (lv.type() == LuaValue.TNUMBER) {
            return lv.todouble();
        }
        if (lv.isstring()) {
            return lv.tojstring();
        }
        if (lv.istable()) {
            return convertTable(lv.checktable());
        }
        // function / userdata：DMP ModInfoParser 返回 nil；不在 JSON 语义内
        return null;
    }

    private static Object convertTable(LuaTable table) {
        List<LuaValue> keys = new ArrayList<>();
        boolean hasNonNumeric = false;
        List<Integer> numericKeys = new ArrayList<>();
        LuaValue k = LuaValue.NIL;
        while (true) {
            LuaValue next = table.next(k).arg1();
            if (next.isnil()) {
                break;
            }
            k = next;
            keys.add(k);
            if (k.isnumber() && isPositiveInteger(k.todouble())) {
                numericKeys.add((int) k.todouble());
            } else {
                hasNonNumeric = true;
            }
        }
        if (!hasNonNumeric && !numericKeys.isEmpty() && isConsecutiveFromOne(numericKeys)) {
            Object[] array = new Object[numericKeys.size()];
            for (LuaValue key : keys) {
                int idx = (int) key.todouble();
                array[idx - 1] = convertLuaValue(table.get(key));
            }
            return Arrays.asList(array);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (LuaValue key : keys) {
            map.put(key.tojstring(), convertLuaValue(table.get(key)));
        }
        return map;
    }

    private static boolean isPositiveInteger(double d) {
        return d == Math.floor(d) && !Double.isInfinite(d) && d > 0;
    }

    private static boolean isConsecutiveFromOne(List<Integer> values) {
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i) != i + 1) {
                return false;
            }
        }
        return true;
    }
}
