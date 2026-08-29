# plugin-dst

GamePlatform 游戏平台的饥荒联机版（Don't Starve Together, DST）服务器管理插件，由独立项目 [dst-admin](https://github.com/hakiGithub/game_platform_manager) 移植而来，以 PF4J 插件 JAR 形式运行于 GamePlatform 宿主平台。

一个插件实例对应一个 DST 集群（cluster）：地面（Master）与洞穴（Caves）两个分片同容器承载，部署形态为 LGSM 容器（`linuxgsm-docker`）。

## 功能

| 菜单 | 说明 |
|---|---|
| 服务器控制台 | 启动 / 停止 / 重启，向分片进程 stdin 注入游戏内 Lua 控制台命令（DST 无 RCON，经 tmux send-keys，见 ADR-0002），全服广播、玩家查询 |
| 房间设置 | 集群配置编辑：`cluster.ini`、`server.ini`、世界生成 `leveldataoverride.lua`（含预设）、`cluster_token.txt` 管理 |
| 玩家管理 | 在线玩家查询、封禁列表维护 |
| Mod 管理 | Workshop mod 搜索、启用与 `modoverrides.lua` 配置 |
| 备份管理 | 集群存档备份 / 恢复 / 下载，基于 ExtensionClient 的备份索引 |

另注册平台任务处理器（TaskHandler）：存档备份、游戏更新、控制台查询，可配合平台定时任务调度（`ScheduleSpec`）使用。

## 仓库结构

```
├── pom.xml                    # PF4J 插件构建（Java 17，独立仓库打包插件 JAR）
├── src/main/java/...          # 插件后端：controller / service / task / extension
├── src/main/resources/
│   ├── plugin.properties      # PF4J 插件清单（plugin.id / gameCode=dst）
│   └── ui/                    # Vue3 前端构建产物（vite build 输出）
├── frontend/                  # Vue3 + Vite 前端源码（Wujie 子应用）
└── docs/
    ├── adr/                   # 架构决策记录 ADR-0001~0004
    ├── agents/                # agent 工作流约定（issue / triage / domain）
    └── risks.md               # 风险登记
```

## 构建

前置：Java 17、Maven 3.8+、Node.js 18+。

```bash
# 1. 安装平台 provided 依赖（在平台仓库下执行一次）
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

- [CONTEXT.md](CONTEXT.md) — 领域术语表（集群 / 分片 / token / LGSM 等统一定义）
- [docs/adr/](docs/adr/) — 关键设计决策：
  - [ADR-0001](docs/adr/0001-deployment-and-instance-model.md) 部署与实例模型（一实例一集群，token 不做池化）
  - [ADR-0002](docs/adr/0002-console-channel.md) 控制台命令通道（tmux send-keys，无 RCON）
  - [ADR-0003](docs/adr/0003-config-source-of-truth.md) 配置唯一事实源（ExtensionClient 只存插件元数据）
  - [ADR-0004](docs/adr/0004-scheduling.md) 定时任务调度
- [docs/risks.md](docs/risks.md) — 风险登记

## 相关仓库

- [game_platform_manager](https://github.com/hakiGithub/game_platform_manager) — GamePlatform 宿主平台
