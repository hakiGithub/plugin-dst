# ADR-0001: 部署与进程模型 — linuxgsm-docker，一个实例 = 一个集群

日期：2026-08-16 · 状态：已接受

## 背景

dst-admin 是"单集群、本地 screen、无数据库"的架构：它跑在游戏服务器同机上，用 `screen -X stuff` 与 DST 进程交互，只管理一个 `MyDediServer` 集群（地面 Master + 洞穴 Caves 两个分片）。GamePlatform 平台是"远程主机、DeployAdapter、多实例"架构，`games/dst.yml` 已注册 gameCode=dst、deployType=`linuxgsm-docker`（LGSM 容器 + tmux）。

## 决策

1. **代码位置**：插件代码在本仓库（`D:\program\ai\plugin-dst`）**独立构建**——单模块 pom（plugin-template 风格），`provided` 依赖本地仓库中的 `game-platform-plugin`/`game-platform-api`（需先在平台仓库 `mvn -pl api,plugin install`）。产物 jar 部署到平台 `plugins/` 目录（`deploy-plugin.sh` 或手动 + `POST /api/pf4j/plugins/load`）。ADR-0007 平台仓库的 `games/dst.yml` 等主应用维护文件仍在平台仓库修改。
    - 修订历史：最初决定放平台仓库 `backend/plugin-dst`（与 plugin-l4d2 并列），后改为本仓库独立开发，平台仓库已回滚该目录。
2. **部署模型**：沿用 `linuxgsm-docker`，不新增裸机/screen 适配。启停、状态机、部署向导全部走平台原生 `InstanceService`/DeployAdapter；插件不重复造进程管理。
3. **实例映射**：一个 GameInstance = 一个完整 DST 集群（地面+洞穴由同一容器承载，LGSM dstserver 支持主从分片，是 DST 社区标准做法）。这符合"开一个服"的心智模型，cluster.ini/token 天然单份。
4. **token 不做池管理**：cluster_token 是 Klei 账号级凭证，明文存于实例目录 `cluster_token.txt`，每实例各存各的；文档提醒用户多实例需不同 Klei 账号。真有多实例撞 token 需求再考虑 token 池。
5. **MVP 范围分两期**：
   - **P1**：服务器控制台（启停/日志/控制台命令/广播）+ 房间设置（token、cluster.ini、server.ini、世界生成预设——预设下拉 + 参数微调，不做全量逐项编辑）。
   - **P2**：Mod 管理、玩家管理（adminlist/blocklist + 在线玩家）、备份、定时备份/更新、智能更新。

## 后果

- 插件唯一的"越界"问题是游戏内控制台交互（见 ADR-0002）。
- 裸机部署（无 docker）用户暂不支持；如未来平台新增适配器可重评。
- 顺手修复 `games/dst.yml` 的 defaultPorts 错误（25565/25566/25575 是 Minecraft 端口，应为 DST 实际端口，以 LGSM dstserver 文档为准）。
