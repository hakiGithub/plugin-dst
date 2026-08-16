# ADR-0002: 控制台通道 — tmux send-keys + 日志解析

日期：2026-08-16 · 状态：已接受

## 背景

DST **没有 RCON**。dst-admin 的所有游戏内操作（优雅关服 `c_shutdown(true)`、广播、踢人、回滚、玩家列表）都依赖与游戏进程同机共享 screen 会话：`screen -S DST_MASTER -p 0 -X stuff "<lua>\n"`。插件运行在平台 JVM 里，与游戏进程隔着 SSH + docker + tmux 三层。l4d2 插件自建 RCON 直连的先例对 DST 不可行。

## 决策

1. **通道**：`FileAccessService.executeCommand(hostId, cmd, timeoutMs)` 发送
   `docker exec <容器> tmux send-keys -t <会话> "<lua 命令>" Enter`。
   会话名在实施时以 LGSM dstserver 实际 tmux 会话名为准验证。
2. **两类命令**：
   - **fire-and-forget**（广播、c_shutdown 等）：send-keys 后同步返回，不等输出。
   - **需要输出**（玩家列表、踢人确认）：封装为 **TaskHandler 异步任务**——send-keys → 轮询 `tail` 服务器日志（带超时）→ 解析结果 → 任务结果返回。dst-admin 本来也是"注入 Lua 打印 + 解析日志"的做法。
3. **不做** `tmux capture-pane` 抓屏解析（脆弱）；如需"控制台回显"页面，P2 再评估。

## 后果

- 优点：零额外组件，复用平台任务系统（进度/日志/超时/取消）。
- 风险：日志解析格式依赖 DST 版本输出；命令超时与轮询间隔需实测调参。
- 备选方案（当时否决）：容器内常驻 HTTP 桥接 agent——可靠但要维护额外组件，验证 send-keys 方案不行后再考虑。
