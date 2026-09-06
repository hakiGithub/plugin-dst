# ADR-0005: mod Lua 解析用嵌入式解释器（LuaJ），退役正则

日期：2026-09-06 · 状态：已接受

## 背景

DMP（dst-management-platform-api，Go 版）解析 modinfo.lua（configuration_options 结构）与 modoverrides.lua（当前配置值）用的是**内嵌 Lua 解释器**（gopher-lua + safeLua 沙箱白名单，`dst\utils.go:123-206`、`utils\safeLua.go:14-39`）。真实工坊 mod 的 modinfo 大量使用函数调用与 i18n（`locale`、`ChooseTranslationTable` 等），结构化解析无法绕开执行 Lua。本插件现有 `DstModService` 用正则解析 modoverrides.lua，对玩家手改文件（ADR-0003 要求容忍手改）偏脆弱。

## 决策

1. 引入 **LuaJ**（纯 JVM，约 600KB）作为 mod Lua 解析底座，modinfo.lua 与 modoverrides.lua 都走它；现有正则解析退役。
2. 复刻 DMP safeLua 沙箱白名单：只开 base/table/string/math 库，禁 `dofile/loadfile/load/loadstring/require/module/setfenv/getfenv/newproxy/collectgarbage`。
3. 注入全局 stub：`locale`、`folder_name`、`ChooseTranslationTable`（对齐 DMP 的 ModInfoParser）。
4. modoverrides.lua 保存仍**确定性重生成整个文件**（直译 DMP `ToLuaCode` + `escapeLuaString` 转义），保持"容忍手改、未知键不保"的既有语义。

## 理由

- 解释器路径经过 DMP 生产验证；正则在真实 mod 面前不可靠（函数型 modinfo 直接解不出 configuration_options，逐项配置功能无从谈起）。
- 沙箱白名单 + 无 IO 是可控的安全边界（执行的是第三方作者写的 Lua）。

## 后果

- 新增约 600KB 依赖（打进插件 JAR）。
- modoverrides 重生成格式需实测游戏加载兼容（输出对齐 DMP 格式，风险低）。
- 未来任何"读游戏 Lua 文件"的需求（如 leveldataoverride 的高级解析）都有了现成底座。
