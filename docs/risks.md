# 风险登记

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | **l4d2 子容器 `@Scheduled` 疑似不生效**：`PluginSpringContextFactory` 未给子容器启用调度，plugin-l4d2 的 MonitorCollectorService/MapCrawlerScheduler 等可能从未触发，仓库无验证记录。 | 平台已有插件的周期功能静默失效；我们的插件若误用同样踩坑。 | plugin-dst 不用子容器 @Scheduled（ADR-0004）；实施 P1 后实测 l4d2 的 @Scheduled 是否触发，结论回馈平台文档/skill。 |
| R2 | **tmux 会话名/日志格式假设未实测**：send-keys 目标会话名、DST 日志输出格式、解析稳定性都基于 dst-admin（screen）类推。 | 控制台通道（ADR-0002）核心能力可能返工。 | P1 第一个里程碑就做"真容器上 send-keys + tail 日志"冒烟验证，先证通道再铺功能。 |
| R3 | `games/dst.yml` defaultPorts 错误（25565 系为 Minecraft 端口）。 | 部署向导开出错误端口。 | 已列入计划顺手修复（属主应用维护文件，ADR-0002 范围隔离的例外条款）。 |
| R4 | 多实例共用同一 Klei 账号 token 会在 Klei 侧冲突。 | 用户多实例开服失败。 | ADR-0001 决策 D10：不做 token 池，文档提醒；有真实需求再上。 |
| R5 | dst-admin 为 Java 8 / Spring Boot 2.1 代码，直接搬运会带入过时实践。 | 代码质量/依赖冲突。 | 只移植"领域逻辑"（ini/lua 渲染、命令构造、日志解析），骨架与风格全部对照 plugin-l4d2/mygame 重写。 |
