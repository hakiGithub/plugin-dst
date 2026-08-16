# plugin-dst 工作文区

本仓库是 **dst-admin → GamePlatform plugin-dst 移植**的规划与文档工作区。插件代码本体位于平台仓库 `D:\program\ai\game_platform_manger\backend\plugin-dst`（见 ADR-0001）。本仓库只放 ADR、术语表、风险记录与实施 ticket。

开发插件时加载用户级技能 `gameplatform-plugin-dev`（平台插件开发权威文档）。

## Agent skills

### Issue tracker

Issues 以本地 markdown 文件形式追踪于 `.scratch/`。见 `docs/agents/issue-tracker.md`。

### Triage labels

使用五个规范 triage 角色的默认标签字符串。见 `docs/agents/triage-labels.md`。

### Domain docs

单上下文布局：根目录 `CONTEXT.md`（术语表）+ `docs/adr/`。见 `docs/agents/domain.md`。
