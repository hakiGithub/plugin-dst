# plugin-dst

《饥荒联机版》（Don't Starve Together）服务器管理插件，作为 PF4J 插件 JAR 运行于 [Game Platform Manager](https://github.com/hakiGithub/game_platform_manager)。

领域逻辑源自 `dst-admin` 移植，并持续吸收 [dst-management-platform-api](https://github.com/miracleEverywhere/dst-management-platform-api)（DMP，Go 版）的功能设计。

## 基本信息

| 项 | 值 |
|---|---|
| `plugin.id` | `plugin-dst` |
| `gameCode` | `dst` |
| 插件版本 | `1.0.0` |
| 部署形态 | LinuxGSM Docker（`linuxgsm-docker`），一个实例对应一个 DST 集群（Master + Caves 双分片同容器） |
| 通信路线 | `tmux send-keys` 注入分片控制台 + 游戏日志解析（DST 原生无 RCON） |
| REST 前缀 | `/api/plugin/dst/` |
| 前端开发端口 | `3110` |

## 功能特性

### 管理菜单（7 项）

菜单由 `DstExtension.getMenus()` 声明：

| 菜单 | 路由 | 说明 |
|---|---|---|
| 服务器控制台 | `/console` | 启动 / 停止 / 重启，向地面或洞穴分片注入 Lua 控制台命令、全服广播、游戏更新 |
| 房间设置 | `/settings` | 集群配置编辑：`cluster.ini`、`server.ini`、世界生成 `leveldataoverride.lua`（含预设）、`cluster_token.txt` 管理 |
| 玩家管理 | `/players` | 在线玩家结构化查询，管理员 / 白名单 / 黑名单维护 |
| 玩家统计 | `/player-stats` | 在线甘特图、人数与时长统计（ECharts）、游戏内聊天记录（含私聊 Whisper）、历史玩家搜索 |
| Mod 管理 | `/mods` | Workshop Mod 搜索与下载（steamcmd + acf 合并）、启用状态、`modoverrides.lua` 与 `configuration_options` 逐项可视化配置 |
| 备份管理 | `/backup` | 集群存档备份 / 恢复（恢复前自动生成安全备份）/ 下载，DST 原生回档快照管理 |
| 定时任务 | `/schedules` | 定时备份 / 重启 / 公告 / 启停、智能更新、自动重置、自动保活，统一走平台 `ScheduleService`，带运行历史与手动触发 |

### 平台扩展点集成

- **任务中心（`TaskHandler`）**：备份/恢复、游戏更新、控制台查询、工坊 Mod 下载等耗时操作异步执行。
- **定时计划（`ScheduledTaskHandler`）**：7 类定时处理器；调度底座由早期自研定时器迁移至平台 `ScheduleService`（ADR-0008）。
- **实例动态信息（`InstanceInfoProvider`）**：向平台实例列表实时供给集群在线人数。

## 架构与关键设计

- **无 RCON 控制台通道（ADR-0002）**：DST 服务端没有 RCON，插件通过 `docker exec` 调用容器内 `tmux -L <socket> send-keys` 向分片进程 stdin 注入命令，再从控制台日志解析执行结果（注意容器内 `linuxgsm` 用户与动态 socket 后缀）。
- **LuaJ 沙箱解析 Mod 配置（ADR-0005）**：使用嵌入式 Lua 解释器 LuaJ 安全解析 `modoverrides.lua` 与模组配置选项；`luaj-jse` 通过 Maven Shade 打入插件 JAR，平台其余 SDK/Spring 依赖均为 `provided` 不打包。
- **配置唯一事实源（ADR-0003）**：`cluster.ini` 等游戏配置文件以实例文件系统为准，插件 `ExtensionClient` 只存插件自管的元数据。
- **玩家数据策略（ADR-0006）**：玩家在线采样落库，聊天日志以游戏日志文件为事实源。
- **智能更新（ADR-0007）**：等待无人在线时再执行更新，版本检测具备三级降级策略。

## 环境要求与 SDK 准备

- JDK 17+、Maven 3.8+、Node.js 18+

插件以 `provided` 依赖 `io.github.hakigithub:gpm-api:1.0.0` 和 `gpm-plugin:1.0.0`。独立构建前，先将平台 SDK 安装到本地 Maven 仓库：

```powershell
mvn -f ..\game_platform_manger\backend\sdk\pom.xml install -DskipTests
```

> 若平台 SDK 代码有更新，需重新执行上述命令，再在本仓库执行 `mvn clean package`。

## 构建与测试

```powershell
# 1. 构建前端（产物直接输出到 src/main/resources/ui/，含 vue-tsc 类型检查）
Push-Location frontend
npm install
npm run build
Pop-Location

# 2. 运行后端测试
mvn test

# 3. 打包插件 JAR（嵌入 LuaJ，写入 PF4J Manifest）
mvn clean package
```

**构建产物**：`target/plugin-dst-1.0.0.jar`（本仓库为单模块 Maven 工程，源码位于根目录 `src/` 下）。

> 如果修改了 `pom.xml` 或编译配置，请使用 `clean package` 避免增量编译残留旧 class。

### GitHub Actions 自动构建

仓库内置两条互不干扰的工作流：

- **单元测试 CI（[`.github/workflows/build.yml`](.github/workflows/build.yml)，工作流名 `test`）**：push 到 `main`/`master`、提交 Pull Request 时自动触发，只从 Maven Central 解析 GamePlatform SDK 并执行 `mvn -B clean test`；**不构建前端、不打包 JAR、不上传任何产物**，推送 `v*` tag 也不会触发。
- **手动打包 JAR（[`.github/workflows/release.yml`](.github/workflows/release.yml)，工作流名 `release`）**：只在 Actions 页面手动 `Run workflow` 触发，用于功能积累一批后打包看效果。流程包含前端构建、`mvn -B clean package` 与 `plugin.properties`/`ui/index.html`/`Plugin-Id` 校验；产物只上传到该次 Actions 运行页的 **Artifacts**（名称 `plugin-dst-jar`，保留 30 天）供下载测试，**不会创建或上传到 GitHub Release**。

下载 Artifact 后放入主平台 `game_platform_manger/backend/plugins/`（或用 `scripts/deploy-plugin.sh` 热部署），即可在「插件扩展台」加载。

## 部署与热更新

### 手动部署

将 `target/plugin-dst-1.0.0.jar` 放入主平台的 `backend/plugins/` 目录并启动平台。

### 热部署（免重启后端）

使用主平台 `scripts/deploy-plugin.sh`（在 Git Bash / WSL 中运行）。由于本仓库的 JAR 输出在根目录 `target/` 而非 `plugin-l4d2-core/target/`，请通过 `--jar` 显式指定绝对路径：

```bash
# 在主平台仓库（game_platform_manger）根目录执行
PLUGIN_ID=plugin-dst JAR_NAME=plugin-dst-1.0.0.jar \
  bash scripts/deploy-plugin.sh --skip-build \
    --jar "D:/program/ai/gpm-workspace/plugin-dst/target/plugin-dst-1.0.0.jar"
```

> `deploy-plugin.sh` 只接受 `--jar <路径>`、`--skip-build`、`--skip-frontend` 选项，不支持把 JAR 路径作为位置参数直接传入。热部署固定使用 `purgeTasks=false` 以保留任务历史。

## 前端开发调试

```powershell
Set-Location frontend
npm run dev    # http://localhost:3110，/api 代理到主平台 http://localhost:8080
```

- 前端仅有 **Wujie 嵌入模式**（hash 路由，由主应用注入 `instanceId` 和 token）和 **Vite dev 模式**两种形态。
- dev 模式下通过 URL 参数指定实例：`http://localhost:3110/?instanceId=<实例ID>`。
- `frontend/src/router` 的路由 `path` 必须与 `DstExtension.getMenus()` 中的声明严格一致，否则菜单点击白屏。

## 项目结构

```text
plugin-dst/
├── pom.xml                          # 独立插件 POM（Java 17，Shade 嵌入 LuaJ）
├── src/
│   ├── main/
│   │   ├── java/com/gameplatform/plugin/dst/
│   │   │   ├── DstPlugin.java       # PF4J 入口
│   │   │   ├── DstExtension.java    # GameEnhancementExtension 实现与菜单声明
│   │   │   ├── controller/          # REST 控制器（/api/plugin/dst/）
│   │   │   ├── service/             # 控制台、配置、Mod、备份、玩家统计等业务逻辑
│   │   │   └── task/                # 任务中心 Handler 与定时计划 Handler
│   │   └── resources/
│   │       ├── plugin.properties    # PF4J 插件清单
│   │       └── ui/                  # 前端构建产物（不入 Git）
│   └── test/                        # JUnit 单元测试
├── frontend/                        # Vue 3 + Vite + Element Plus + ECharts 子应用
└── docs/
    ├── adr/                         # 架构决策记录 ADR-0001 ~ 0008
    ├── agents/                      # Agent 协作流程约定
    └── risks.md                     # 风险登记表
```

## 文档

- [CONTEXT.md](CONTEXT.md) — 领域术语表（集群 / 分片 / 智能更新 / 玩家采样 / DMP 对照等）
- [docs/adr/](docs/adr/) — 关键架构决策：
  - [ADR-0001](docs/adr/0001-deployment-and-instance-model.md)：部署与实例模型（一实例一集群，token 不做池化）
  - [ADR-0002](docs/adr/0002-console-channel.md)：控制台命令通道（tmux send-keys，无 RCON）
  - [ADR-0003](docs/adr/0003-config-source-of-truth.md)：配置唯一事实源
  - [ADR-0004](docs/adr/0004-scheduling.md)：定时任务调度（调度底座部分已由 ADR-0008 修订）
  - [ADR-0005](docs/adr/0005-mod-lua-embedded-interpreter.md)：Mod Lua 嵌入式解释器（LuaJ 沙箱）
  - [ADR-0006](docs/adr/0006-player-data-storage.md)：玩家数据存储策略
  - [ADR-0007](docs/adr/0007-smart-update-policy.md)：智能更新策略
  - [ADR-0008](docs/adr/0008-scheduling-platform-schedule-service.md)：调度底座迁移至平台 ScheduleService
- [docs/risks.md](docs/risks.md) — 风险登记表
- [AGENTS.md](AGENTS.md) — Agent 协作约定

## 相关仓库与许可证

- 宿主平台：[hakiGithub/game_platform_manager](https://github.com/hakiGithub/game_platform_manager)
- 功能移植参考：[miracleEverywhere/dst-management-platform-api](https://github.com/miracleEverywhere/dst-management-platform-api)

本仓库暂未附带 `LICENSE` 文件，默认保留所有权利。
