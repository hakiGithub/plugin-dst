# dst-admin → GamePlatform plugin-dst 移植计划

## 已定稿的设计决策（本次拷问产出）

| # | 决策 |
|---|---|
| D1 | 插件代码放平台仓库 `backend/plugin-dst`（与 plugin-l4d2 并列）；本目录 `plugin-dst` 作为规划/文档工作区 |
| D2 | 部署模型沿用平台已注册的 `linuxgsm-docker`（dst.yml），启停/状态走平台原生 InstanceService |
| D3 | 控制台通道：`FileAccessService.executeCommand` → `docker exec <容器> tmux send-keys` 发 Lua 命令；输出靠 tail 服务器日志解析 |
| D4 | MVP 分两期：P1 = 控制台（启停/日志/命令/广播）+ 房间设置（token/cluster.ini/server.ini/世界生成预设）；P2 = Mod 管理、玩家管理、备份、定时备份/更新 |
| D5 | 一个 Instance = 一个完整 DST 集群（地面+洞穴同容器承载） |
| D6 | 配置以实例目录的游戏文件为唯一事实源（InstanceFileService 直接读写）；ExtensionClient 只存插件元数据（备份索引等） |
| D7 | 需要输出的控制台命令封装为 TaskHandler 异步任务（send-keys → 轮询 tail 日志 → 解析） |
| D8 | 定时能力：插件自管 ScheduledExecutorService（start/stop 钩子起停），不用子容器 @Scheduled（l4d2 先例存疑）；全部放 P2 |
| D9 | 游戏更新用 LGSM 命令 `./dstserver update`；实施时查证 DeployAdapter 是否已有 update 语义，有则走平台 |
| D10 | token 不做池管理，每实例各存各的，文档提醒多实例需不同 Klei 账号 |

## 第一步：文档工作区初始化（本目录）

1. `git init` + 运行 setup-matt-pocock-skills（issue tracker + domain doc 布局）
2. 写 ADR：
   - ADR-0001 部署与进程模型（linuxgsm-docker + Instance=集群）
   - ADR-0002 控制台通道（tmux send-keys + 日志解析，DST 无 RCON）
   - ADR-0003 配置事实源（文件为源，ExtensionClient 只存元数据）
   - ADR-0004 定时能力（自管线程池，规避子容器 @Scheduled 疑点）
3. 写 glossary（cluster/shard/token/screen→tmux/世界生成等 DST 域术语 + 平台术语映射）
4. 附带风险记录：l4d2 子容器 @Scheduled 是否生效需运行时实测并回馈平台文档

## 第二步：平台仓库修复

- 修 `backend/core/src/main/resources/games/dst.yml` defaultPorts：25565/25566/25575 → DST 实际端口（10999 游戏端口、27015-27030 Steam 等，实施时以 LGSM dstserver 文档为准）

## 第三步：P1 插件实现（平台仓库 backend/plugin-dst）

骨架（对照 examples/plugin-mygame 与 plugin-l4d2）：
1. Maven 模块 + `plugin.properties`（plugin.id=dst、gameCode=dst）
2. `DstPlugin`（PF4J 入口）+ `DstExtension implements GameEnhancementExtension`，`getMenus()` 声明 5 个菜单（均 requireInstance=true）：服务器控制台 / 房间设置 / Mod 管理 / 玩家管理 / 备份管理（后三个 P2 前可先返回占位页或暂不注册）
3. `DstConsoleService`：tmux send-keys 封装（fire-and-forget 命令同步返回；需输出命令走 TaskHandler）
4. `DstConfigFileService`：cluster.ini / server.ini / cluster_token.txt / leveldataoverride.lua 的读写渲染（参考 dst-admin 的 SettingService 生成逻辑，Java 8 代码需现代化）
5. 控制器：`/api/plugin/dst/...`（console、settings）
6. 前端 `frontend/`：Vue 3 + Vite，detectMode() 双模式，路由 path 与 getMenus() 严格对齐；复制平台 variables.scss token（ADR-0007）
7. 部署验证：`deploy-plugin.sh` 热部署，`GET /api/pf4j/plugin/dst/manifest` 校验菜单

P1 验收：真实 linuxgsm-docker DST 实例上完成 部署→填 token→改设置→启停→发广播→看日志 全流程。

## 第四步：P2（另立 ticket，不在本次）

Mod 管理、玩家管理、备份、定时任务、智能更新。

## 说明

- 本轮仅执行第一、二步（文档 + dst.yml 修复）；第三步 P1 实现建议在文档落地后按 ticket 推进（可用 /to-tickets 产出）
- grill-with-docs 的产出（ADR/glossary）在退出计划模式获批准后写入本目录