# CONTEXT — plugin-dst 术语表

本项目的领域：将 dst-admin（单机版饥荒联机版服务器管理面板）移植为 GamePlatform 平台的 dst 插件。以下术语按"含义精确、避免同义词漂移"定义。

## DST（饥荒联机版）域术语

| 术语 | 定义 |
|---|---|
| **集群（cluster）** | 一个完整的 DST 服务器存档单元，对应 `~/.klei/DoNotStarveTogether/<cluster_name>/` 目录：cluster.ini、cluster_token.txt、adminlist.txt、blocklist.txt 及各分片子目录。 |
| **分片（shard）** | 集群内的一个游戏进程。标准配置两个：**Master（地面）** 与 **Caves（洞穴）**。同一集群的分片共享 cluster.ini 但各有 server.ini。 |
| **token（cluster_token）** | Klei 账号级服务器凭证，明文存于集群目录 `cluster_token.txt`。一个 Klei 账号的 token 不能同时跑多个集群（多实例需不同账号）。本项目**不做 token 池管理**（ADR-0001）。 |
| **世界生成（leveldataoverride.lua）** | 每分片一份的世界生成参数文件（地形/资源/季节等），首启生效。 |
| **modoverrides.lua** | 每分片一份的 mod 启用与配置文件。 |
| **游戏内控制台命令** | DST 服务器 stdin 接受的 Lua 命令（`c_shutdown`、`c_listallplayers`、`TheNet:...` 等）。DST **没有 RCON**，唯一注入通道是进程 stdin（dst-admin 用 screen stuff；本项目用 tmux send-keys，见 ADR-0002）。 |

## 平台术语映射

| 平台概念 | 本项目用法 |
|---|---|
| **GameInstance（实例）** | 一个实例 = 一个完整集群（地面+洞穴同容器承载）。见 ADR-0001。 |
| **deployType `linuxgsm-docker`** | dst.yml 注册的部署形态：LGSM 容器（`gameservermanagers/gameserver:dst`），命令经 `docker exec` 进入。 |
| **LGSM（LinuxGSM）** | 容器内的游戏服务器管理脚本，`./dstserver start/stop/update/console` 等；console 会话跑在 tmux 里。 |
| **宿主服务面** | 插件可注入的平台服务：`InstanceQueryService`（启停/状态/日志/executeCommand）、`InstanceFileService`（实例文件 SPI）、`FileAccessService`（主机级 SFTP + executeCommand）、`TaskService`（异步任务）。 |
| **ExtensionClient** | 插件持久化唯一入口。本项目**只存插件发明的元数据**（备份索引等），不存游戏配置（见 ADR-0003）。 |

## 避免的近义说法

- 说"集群"不说"房间/存档组"（dst-admin 的"房间设置"指集群配置编辑）。
- 说"分片"不说"服/世界进程"（"世界"专指世界生成结果）。
- 说"控制台命令"不说"RCON 命令"（DST 无 RCON）。
