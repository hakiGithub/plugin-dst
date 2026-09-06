# ADR-0008: 调度底座 — 用户定时任务迁平台 ScheduleService（修订 ADR-0004）

日期：2026-09-06 · 状态：已接受（修订 ADR-0004 的决策 2）

## 背景

ADR-0004 选"插件自管 ScheduledExecutorService"的依据有二：(a) 子容器 `@Scheduled` 不生效疑点（R1）；(b) "平台没有面向用户的 cron/计划任务功能"。2026-09-06 平台仓库代码级调查证实：(a) 成立——`PluginSpringContextFactory` 未注册 TaskScheduler/ScheduledAnnotationBeanPostProcessor，`@EnableScheduling` 仅在主容器（BeanPostProcessor 不跨容器继承），plugin-l4d2 的 `MapCrawlerScheduler` cron 确实从未触发；但 (b) **已过时**——平台现已有完整调度体系：`ScheduleService`（编程式 create/update/enable/disable/trigger + 运行历史 listRuns/getRunLogs + 并发 SKIPPED 防护 + 独立线程池，平台 ADR-0011）+ 插件注册 `ScheduledTaskHandler` + `ScheduledTaskDeclarationExtension`（声明式默认计划）。

## 决策

1. **用户可见的定时任务族**（定时备份/定时重启/定时公告/定时启停/智能更新检查/自动重置/保活）统一走平台 `ScheduleService` + 插件注册的 `ScheduledTaskHandler`（key 前缀 `dst-`，payload 含 instanceId 与任务参数）；现有 `DstScheduleService` 的备份调度与 `ScheduleResource` 实体退役（无生产数据，直接切换）。
2. **高频内部心跳不进平台计划**：玩家采样 5 分钟 tick 留在插件自管 fixed-rate 线程——作为平台计划会刷出海量运行记录污染任务中心。
3. 不在子容器开启 `@EnableScheduling`。

## 理由

- 平台调度白送：运行历史/日志、手动触发、enable/disable、并发防重、平台 UI 可见可管——自管方案这些全要自己造。
- R1 证据链同时解除了"平台调度不可信"的顾虑：不生效的只是子容器 @Scheduled 这个通道，ScheduleService 是平台主容器自有的引擎，与子容器无关。

## 后果

- 实例删除时插件需清理自己创建的 ScheduleService 计划。实现说明（2026-09-06 补记）：PluginContext 不暴露子容器、PF4J 扩展类无法注入 Spring Bean，故 `onInstanceDelete` 回调不做清理，改为**触发时惰性自清理**——任一 dst-* 计划触发时发现实例不存在（`DstInstanceSupport.INSTANCE_NOT_FOUND_PREFIX`），由处理器基座删除该实例全部类型的计划。
- R1 风险登记结案；证据链与结论回馈平台文档（gameplatform-plugin-dev skill）待办。
- ADR-0004 的其余决策（定时放二期、LGSM update 通道、智能更新依赖控制台查询）继续有效。
