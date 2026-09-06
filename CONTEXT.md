# CONTEXT — plugin-dst 术语表

本项目的领域：将 dst-admin（单机版饥荒联机版服务器管理面板）移植为 GamePlatform 平台的 dst 插件，并持续移植 **DMP**（dst-management-platform-api，Go 语言版饥荒管理平台）的新功能。以下术语按"含义精确、避免同义词漂移"定义。

## DST（饥荒联机版）域术语

| 术语 | 定义 |
|---|---|
| **集群（cluster）** | 一个完整的 DST 服务器存档单元，对应 `~/.klei/DoNotStarveTogether/<cluster_name>/` 目录：cluster.ini、cluster_token.txt、adminlist.txt、blocklist.txt 及各分片子目录。 |
| **分片（shard）** | 集群内的一个游戏进程。标准配置两个：**Master（地面）** 与 **Caves（洞穴）**。同一集群的分片共享 cluster.ini 但各有 server.ini。 |
| **token（cluster_token）** | Klei 账号级服务器凭证，明文存于集群目录 `cluster_token.txt`。一个 Klei 账号的 token 不能同时跑多个集群（多实例需不同账号）。本项目**不做 token 池管理**（ADR-0001）。 |
| **世界生成（leveldataoverride.lua）** | 每分片一份的世界生成参数文件（地形/资源/季节等），首启生效。 |
| **modoverrides.lua** | 每分片一份的 mod 启用与配置文件。 |
| **modinfo.lua** | 创意工坊 mod 自带的定义文件，声明该 mod 的配置项（configuration_options），是 mod"逐项配置"表单的数据来源。 |
| **智能更新** | 定时检测游戏新版本，且仅在实例无人在线时自动执行游戏更新并重启实例的定时策略（区别于控制台页的手动"游戏更新"）。 |
| **玩家采样** | 周期性（默认 5 分钟）记录的实例在线玩家数据点，是甘特图与统计图的原始数据。 |
| **聊天记录** | 玩家游戏内公开消息与私聊（Whisper）的历史，从服务器日志解析而来。 |
| **定时启停** | 按时刻自动 start/stop 实例。 |
| **游戏内控制台命令** | DST 服务器 stdin 接受的 Lua 命令（`c_shutdown`、`c_listallplayers`、`TheNet:...` 等）。DST **没有 RCON**，唯一注入通道是进程 stdin（dst-admin 用 screen stuff；本项目用 tmux send-keys，见 ADR-0002）。 |

## 平台术语映射

| 平台概念 | 本项目用法 |
|---|---|
| **GameInstance（实例）** | 一个实例 = 一个完整集群（地面+洞穴同容器承载）。见 ADR-0001。 |
| **deployType `linuxgsm-docker`** | dst.yml 注册的部署形态：LGSM 容器（`gameservermanagers/gameserver:dst`），命令经 `docker exec` 进入。 |
| **LGSM（LinuxGSM）** | 容器内的游戏服务器管理脚本，`./dstserver start/stop/update/console` 等；console 会话跑在 tmux 里。 |
| **宿主服务面** | 插件可注入的平台服务（共 9 个）：`InstanceQueryService`（启停/状态/日志/executeCommand）、`InstanceFileService`（实例文件 SPI）、`FileAccessService`（主机级 SFTP + executeCommand）、`TaskService`（异步任务）、`HostQueryService`（主机指标）、`ScheduleService`（平台定时计划：create/enable/disable + 运行历史）、`SshTunnelService`（SSH 端口转发）、`RconService`（RCON，**DST 不适用**，DST 无 RCON）、`ExtensionClient`（持久化）。 |
| **ExtensionClient** | 插件持久化唯一入口。本项目**只存插件发明的元数据**（备份索引等），不存游戏配置（见 ADR-0003）。 |

## 避免的近义说法

- 说"集群"不说"房间/存档组"（dst-admin 与 DMP 的"房间 room"都指集群）。
- 说"分片"不说"服/世界进程"（"世界"专指世界生成结果；DMP 的"World"≈ 本项目的"分片"）。
- 说"控制台命令"不说"RCON 命令"（DST 无 RCON）。
- DMP 的"插件"（TMI、ai_chat 等游戏内 mod 包）不是 GamePlatform 插件（PF4J JAR）；指前者时说"游戏内插件"。
- 说"智能更新"不说"自动更新"；说"玩家采样"不说"玩家快照"（"快照"留给存档域）。
- 说"定时启停"不说"定时开关机"（DMP 用语，易误读为主机电源）。
