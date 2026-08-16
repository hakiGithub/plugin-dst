# ADR-0003: 配置事实源 — 实例目录的游戏文件

日期：2026-08-16 · 状态：已接受

## 背景

dst-admin 把房间设置直接写成 DST 原生文件：cluster.ini、server.ini（Master/Caves 各一份）、cluster_token.txt、modoverrides.lua、leveldataoverride.lua。平台插件的持久化入口是 ExtensionClient（数据库）。

## 决策

1. **文件即事实源**：插件通过 `InstanceFileService` 直接读写实例目录里的 DST 原生文件。表单编辑 = 读文件 → 渲染表单 → 写回（渲染逻辑参考 dst-admin SettingService，Java 8 代码需现代化）。
2. **ExtensionClient 只存插件发明的元数据**（备份记录索引、mod 预设收藏等），不存集群配置副本，不做"同步引擎"下发文件。

## 理由

- 避免双事实源同步噩梦；用户手改文件（DST 社区常态）不会和数据库打架。
- 游戏配置文件是"游戏拥有的文件"（性质不同于 l4d2 的地图/插件资源这类"插件发明的资源"）。
- 实例删除即配置消失，语义诚实。

## 后果

- 表单渲染要容忍未知键/手改内容（保留未知键原样写回，避免破坏用户手改）。
- 没有跨实例的配置模板能力；如需要，P2 之后用 ExtensionClient 存"预设收藏"实现（仍是元数据，不是事实源）。
