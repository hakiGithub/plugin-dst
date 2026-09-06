# plugin-dst

GamePlatform 游戏平台的饥荒联机版（Don't Starve Together, DST）服务器管理插件，以 PF4J 插件 JAR 形式运行于 GamePlatform 宿主平台。领域逻辑源自 [dst-admin](https://github.com/hakiGithub/game_platform_manager)，并持续移植 [dst-management-platform-api](https://github.com/miracleEverywhere/dst-management-platform-api)（DMP，Go 版）的新功能（ADR-0005~0008 对应 DMP 移植第一批）。

一个插件实例对应一个 DST 集群（cluster）：地面（Master）与洞穴（Caves）两个分片同容器承载，部署形态为 LGSM 容器（`linuxgsm-docker`）。

## 功能

| 菜单 | 说明 |
|---|---|
| 服务器控制台 | 启动 / 停止 / 重启，向分片进程 stdin 注入游戏内 Lua 控制台命令（DST 无 RCON，经 tmux send-keys，见 ADR-0002），全服广播、游戏更新 |
| 房间设置 | 集群配置编辑：`cluster.ini`、`server.ini`、世界生成 `leveldataoverride.lua`（含预设）、`cluster_token.txt` 管理 |
| 玩家管理 | 在线玩家结构化查询、管理员 / 白名单 / 黑名单维护 |
| 玩家统计 | 在线甘特图、人数/时长统计（ECharts）、游戏内聊天记录（含 Whisper）、历史玩家搜索（ADR-0006） |
| Mod 管理 | Workshop mod 搜索 / 下载（steamcmd + acf 合并）、启用、`modoverrides.lua` 与 `configuration_options` 逐项配置（LuaJ 沙箱解析，ADR-0005） |
| 备份管理 | 集群存档备份 / 恢复（恢复前自动安全备份）/ 下载，DST 原生回档快照管理 |
| 定时任务 | 定时备份 / 重启 / 公告 / 启停、智能更新（无人在线才更，ADR-0007）、自动重置、自动保活（双信号）——统一走平台 ScheduleService（ADR-0008），带运行历史与手动触发 |

另注册平台任务处理器（TaskHandler）：备份/恢复、游戏更新、控制台查询、工坊 mod 下载；定时处理器（ScheduledTaskHandler）7 类；InstanceInfoProvider 向平台实例列表供给在线人数。

## 仓库结构

```
├── pom.xml                    # PF4J 插件构建（Java 17，独立仓库打包插件 JAR）
├── src/main/java/...          # 插件后端：controller / service / task / extension / util
├── src/main/resources/
│   ├── plugin.properties      # PF4J 插件清单（plugin.id / gameCode=dst）
│   └── ui/                    # Vue3 前端构建产物（vite build 输出）
├── frontend/                  # Vue3 + Vite 前端源码（Wujie 子应用）
└── docs/
    ├── adr/                   # 架构决策记录 ADR-0001~0008
    ├── agents/                # agent 工作流约定（issue / triage / domain）
    └── risks.md               # 风险登记
```

## 构建

前置：Java 17、Maven 3.8+、Node.js 18+。

```bash
# 1. 安装平台 provided 依赖（在平台仓库下执行一次；平台版本 1.0.0-SNAPSHOT）
cd <game-platform>/backend
mvn -pl api,plugin install -DskipTests

# 2. 构建前端（产物写入 src/main/resources/ui/）
cd frontend
npm install && npm run build

# 3. 打包插件 JAR（仓库根目录）
mvn package
```

产物为 `target/plugin-dst-1.0.0.jar`。

## 部署

将插件 JAR 放入 GamePlatform 平台的 `plugins/` 目录后重启平台，或使用平台脚本热部署：

```bash
<game-platform>/scripts/deploy-plugin.sh target/plugin-dst-1.0.0.jar
```

## 文档

- [CONTEXT.md](CONTEXT.md) — 领域术语表（集群 / 分片 / 智能更新 / 玩家采样 / DMP 对照等）
- [docs/adr/](docs/adr/) — 关键设计决策：
  - [ADR-0001](docs/adr/0001-deployment-and-instance-model.md) 部署与实例模型（一实例一集群，token 不做池化）
  - [ADR-0002](docs/adr/0002-console-channel.md) 控制台命令通道（tmux send-keys，无 RCON）
  - [ADR-0003](docs/adr/0003-config-source-of-truth.md) 配置唯一事实源（ExtensionClient 只存插件元数据）
  - [ADR-0004](docs/adr/0004-scheduling.md) 定时任务调度（2026-09 起调度底座部分修订，见 ADR-0008）
  - [ADR-0005](docs/adr/0005-mod-lua-embedded-interpreter.md) mod Lua 解析用嵌入式解释器（LuaJ 沙箱）
  - [ADR-0006](docs/adr/0006-player-data-storage.md) 玩家数据存储策略（采样落库，聊天日志即事实源）
  - [ADR-0007](docs/adr/0007-smart-update-policy.md) 智能更新策略（等待无人在线，版本检测三级降级）
  - [ADR-0008](docs/adr/0008-scheduling-platform-schedule-service.md) 调度底座迁平台 ScheduleService
- [docs/risks.md](docs/risks.md) — 风险登记（R1 已结案；R2 真容器实测项见各 spec）

## 相关仓库

- [game_platform_manager](https://github.com/hakiGithub/game_platform_manager) — GamePlatform 宿主平台
- [dst-management-platform-api](https://github.com/miracleEverywhere/dst-management-platform-api) — DMP（移植源）
