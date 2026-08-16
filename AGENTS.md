# plugin-dst 插件仓库

**dst-admin → GamePlatform plugin-dst 移植**的插件本体仓库：Java 后端（PF4J 插件 JAR，`src/` + `pom.xml`）+ Vue3 前端（`frontend/`，产物输出到 `src/main/resources/ui/`）+ 设计文档（`docs/`）。

开发插件时加载用户级技能 `gameplatform-plugin-dev`（平台插件开发权威文档）。

构建：
- 后端：`mvn package`（需先在平台仓库 `backend/` 下 `mvn -pl api,plugin install -DskipTests` 安装 provided 依赖到本地仓库）
- 前端：`cd frontend && npm install && npm run build`（产物进 `src/main/resources/ui/`，再 `mvn package` 打入 jar）
- 部署：jar 放入平台 `plugins/`，或用平台 `scripts/deploy-plugin.sh` 热部署

## Agent skills

### Issue tracker

Issues 以本地 markdown 文件形式追踪于 `.scratch/`。见 `docs/agents/issue-tracker.md`。

### Triage labels

使用五个规范 triage 角色的默认标签字符串。见 `docs/agents/triage-labels.md`。

### Domain docs

单上下文布局：根目录 `CONTEXT.md`（术语表）+ `docs/adr/`。见 `docs/agents/domain.md`。
