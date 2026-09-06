# 风险登记

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | **l4d2 子容器 `@Scheduled` 疑似不生效**：`PluginSpringContextFactory` 未给子容器启用调度，plugin-l4d2 的 MonitorCollectorService/MapCrawlerScheduler 等可能从未触发，仓库无验证记录。 | 平台已有插件的周期功能静默失效；我们的插件若误用同样踩坑。 | plugin-dst 不用子容器 @Scheduled（ADR-0004）；实施 P1 后实测 l4d2 的 @Scheduled 是否触发，结论回馈平台文档/skill。**2026-09-06 代码级证实**：子容器未注册 TaskScheduler/ScheduledAnnotationBeanPostProcessor，@EnableScheduling 仅在主容器（BPP 不跨容器继承），l4d2 的 cron 确实不触发；平台另有 ScheduleService 体系可用（ADR-0008）。回馈平台文档待办。 |
| R2 | **tmux 会话名/日志格式假设未实测**：send-keys 目标会话名、DST 日志输出格式、解析稳定性都基于 dst-admin（screen）类推。 | 控制台通道（ADR-0002）核心能力可能返工。 | P1 第一个里程碑就做"真容器上 send-keys + tail 日志"冒烟验证，先证通道再铺功能。**2026-09-06 通道实测通过并修正**：tmux 需 `-u linuxgsm` + `-L <socket>`（LGSM 自定义 socket，动态发现），原命令在真容器上必失败，已修（ADR-0002 修订）；日志输出格式解析仍待玩家域功能真机回归。 |
| R3 | `games/dst.yml` defaultPorts 错误（25565 系为 Minecraft 端口）。 | 部署向导开出错误端口。 | 已列入计划顺手修复（属主应用维护文件，ADR-0002 范围隔离的例外条款）。 |
| R4 | 多实例共用同一 Klei 账号 token 会在 Klei 侧冲突。 | 用户多实例开服失败。 | ADR-0001 决策 D10：不做 token 池，文档提醒；有真实需求再上。 |
| R5 | dst-admin 为 Java 8 / Spring Boot 2.1 代码，直接搬运会带入过时实践。 | 代码质量/依赖冲突。 | 只移植"领域逻辑"（ini/lua 渲染、命令构造、日志解析），骨架与风格全部对照 plugin-l4d2/mygame 重写。 |
| R6 | **mod 下载的 acf 合并在 LGSM 容器未实测**：DMP 的 `appworkshop_322330.acf` 手术基于其自管目录布局，LGSM serverfiles 布局差异可能使游戏不识别下载的 mod。 | ④ 包工坊下载返工。 | 直译 DMP 管线 + 真容器冒烟（下载→启动→游戏加载 mod）；失败退化为写 `dedicated_server_mods_setup.lua` 交给游戏原生下载机制。 |
| R7 | **版本检测外部依赖脆弱**：Klei 论坛页有 Cloudflare 防护，两个第三方版本 API 无 SLA。 | 智能更新可能"永不触发"。 | 三级降级 + 服务端版本缓存 1h；全部失效时静默跳过，手动更新按钮兜底（ADR-0007）。 |
| R8 | **保活误报**：DST 开启 `pause_when_empty` 时空场日志时间戳停滞，纯日志心跳会误判假死并重启实例。 | 在线玩家掉线/回档。 | 双信号（进程存在性 + 日志心跳）都异常才重启；保活默认关闭，文档说明（schedule-domain/04）。 |
