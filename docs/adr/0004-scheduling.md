# ADR-0004: 定时能力 — 插件自管线程池，不用子容器 @Scheduled

日期：2026-08-16 · 状态：已接受（2026-09-06 部分修订：调度底座决策更新，见 ADR-0008）

## 背景

dst-admin 有定时备份与智能更新（无人在线时自动 steamcmd 更新）。探查平台仓库发现：

- 平台**没有**面向用户的 cron/计划任务功能（TaskCenter 是一次性异步任务队列）。
- plugin-l4d2 在插件子容器里大量使用 `@Scheduled`，但 `PluginSpringContextFactory` 创建子容器时**未 `@EnableScheduling`、未注册 `ScheduledAnnotationBeanPostProcessor`**。按 Spring 标准语义（BPP 的 `onApplicationEvent` 校验 `applicationContext` 同一性），子容器里的 `@Scheduled` 不会被主容器调度器处理——**l4d2 的 @Scheduled 可能根本不生效**，仓库内无验证记录。这是一个已登记的平台疑点（见 `docs/risks.md`）。

## 决策

1. **定时能力全部放 P2**（定时备份、智能更新）。P1 只有手动按钮。
2. 实现方式：**插件自管 `ScheduledExecutorService`**——插件 start 钩子起线程池，stop 钩子关闭。不依赖 Spring 调度跨容器语义。
3. 游戏更新命令用 LGSM 标准 `./dstserver update`；实施时先查证平台 DeployAdapter 是否已有 update 语义，有则走平台。
4. 智能更新依赖在线玩家查询（ADR-0002 的控制台任务）。

## 后果

- 语义确定可控，不受平台子容器调度疑点影响。
- cron 表达式能力（如"每天 4 点备份"）需自己实现简单的 next-fire-time 计算，或 P2 时再评估引入表达式库。
- 无论选型如何，都应在插件加载后实测 l4d2 的 `@Scheduled` 是否触发，把结论回馈给平台文档（gameplatform-plugin-dev 技能）。
