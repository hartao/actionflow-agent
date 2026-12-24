# Session Handoff

- **更新时间**: 2026-12-24 21:23
- **当前目标**: 以真实分支、测试、PR 流程开发 ActionFlow-Agent；当前正完成项目级公共 Maven 配置，随后进入 PostgreSQL 与订单查询迭代。
- **来源锚点**: 当前分支 `chore/maven-public-settings`；基点/远程 main `2119c1eab1bf4978d417611262764d94875dd6b0`；开发目录 `D:\ActionFlow-Agent`

## 1. 当前精确状态（Verified State）
- **文件/Git 状态**:
  - 当前位于 `chore/maven-public-settings`，从最新 `main` 提交 `2119c1e` 创建；工作区未提交、未推送。
  - PR #2 已合并：Java `core-api` 骨架已进入远程 `main`，包含 Java 21、Spring Boot 3.4.13、MVC、虚拟线程、Maven Wrapper、`/health` 和集成测试。
  - 当前新增未跟踪文件：`apps/core-api/.mvn/settings.xml`、`apps/core-api/.mvn/maven.config`。
  - 当前修改：`README.md`（新增项目级 Maven 镜像说明）；本次又更新了 `docs/HANDOFF.md`。
  - `.mvn/settings.xml` 仅配置 `aliyun-public -> https://maven.aliyun.com/repository/public`，`mirrorOf=central`，无账号、密码或公司仓库。
  - `.mvn/maven.config` 必须分两行：`--settings` 与 `.mvn/settings.xml`，不能只写一行。
  - `git diff --check` 对当前已跟踪修改通过；最终提交前仍需检查全部暂存 Diff 与未跟踪文件。
- **已验证结果**:
  - `.\mvnw.cmd help:effective-settings "-Doutput=target/effective-settings.xml"`：BUILD SUCCESS。
  - 生成的 `target/effective-settings.xml` 含 `aliyun-public`，不含 `deepexi-nexus` 或 `nexus.deepexi.com`。
  - 使用新配置执行 `.\mvnw.cmd --no-transfer-progress test`：BUILD SUCCESS。
  - 测试报告：`HealthControllerIntegrationTest`，Tests run 1、Failures 0、Errors 0、Skipped 0，耗时 5.809s。
  - PR #2 阶段已额外实测：Jar 启动后 `GET /health` 返回 HTTP 200 与 `{"status":"UP","service":"core-api"}`。
- **IDE/Maven 当前状态**:
  - IDEA 2023.3.1 已关联 `apps/core-api/pom.xml`，Maven 工具窗口可用。
  - IDEA 原设置仍可能覆盖为 `D:\develop\apache-maven-3.6.1\conf\settings.xml`，这是公司 Maven 3.6.1 配置。
  - 用户需在 IDEA 选择新文件 `D:\ActionFlow-Agent\apps\core-api\.mvn\settings.xml`，Maven home 使用 Wrapper 或 Bundled Maven 3，Local repository 不做公司路径覆盖，然后 Reload Maven。
  - 全局 `C:\Users\32022\.m2\settings.xml` 未修改；公司 settings 未修改，任何凭据均未提交。
- **环境状态**:
  - JDK/Javac `21.0.13.1`，路径 `D:\develop\jdk-21`；Maven Wrapper 3.3.2 / Maven 3.9.11。
  - Python 3.11.17、uv 0.14.0；虚拟环境 `apps/agent-engine/.venv`；IDEA 已装匹配版 Python 插件。
  - IDEA 低内存参数：Xms128m、Xmx1024m、CodeCache256m、CICompilerCount2；MarsCode/Qoder/CalEx 已禁用。
  - 新克隆尚无 `.env`，Docker 当前未启动；数据库迭代时再创建本地配置并启动 PG/Redis。
  - GitHub：`https://github.com/hartao/actionflow-agent`，CLI 已授权 `hartao`。
- **协作偏好与未完成事项**:
  - 后续几轮由用户亲手 `git add`、中文 Commit、Push、创建 PR 和合并；AI 未经明确要求不得代为执行这些远程写操作。
  - 当前 Maven chore 尚未提交；IDEA 的新 settings 选择尚未由用户确认。
  - GitHub Actions CI 尚未接入；当前证据均为本地命令和测试报告。
  - OpenAI 兼容中转站的 chat/tool_calling/embeddings 尚未实测。

## 2. 关键决策与原因（Decisions & Why）
- **项目级 Maven 配置**: 使用 `.mvn/settings.xml + .mvn/maven.config`，不改公司或用户全局配置 —— 保证个人开源项目独立、可复现、无私有凭据。
- **公共镜像**: 选阿里云公共仓库且 `mirrorOf=central`，不使用 `*` —— 避免未来专用仓库被强制转发。
- **小垂直切片**: 每轮只做一件事；Maven 配置是独立 `chore`，不与订单业务混改。
- **提交规范**: 保留 Conventional Commit 类型前缀，说明统一中文，例如 `chore: 使用项目级公共 Maven 镜像`。
- **技术边界**: Java 独占订单/退款/审批事务；Python 负责 LangGraph/RAG/MCP 适配，通过受控 API 调用 Java，不直接写业务表。
- **检索路线**: PostgreSQL 是政策真相源与生产基线；ES/Milvus 仅后续本地学习 Profile，不进入 2C2G 生产环境。
- **资源约束**: 本机 Docker 默认只跑 PG/Redis，WSL 4GB；Java/Python 宿主机运行；服务器只拉取镜像，禁止 Maven/Docker 构建。
- **安全与真实性**: `.env`、密钥、IDE 文件和构建产物不得提交；完成声明必须基于实际 Git 状态和测试，不靠对话记忆。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）
- ❌ 把公司 Nexus 或全局 Maven 配置直接用于个人开源项目 —— 有私有地址、凭据和 CI 不可复现风险。
- ❌ `.mvn/maven.config` 写 `--settings .mvn/settings.xml` 单行 —— Maven 报 `Unrecognized option`；参数与值必须分两行。
- ❌ 在 IDEA 中选择尚未创建的 `.mvn/settings.xml` —— 文件选择器当然找不到；本轮已真实创建并验证。
- ❌ 以为 Checkout 会更新 main —— Checkout 只切本地分支；应 `git checkout main` 后 `git pull --ff-only origin main`。
- ❌ 直接 Checkout `origin/main` 开发 —— 可能进入 Detached HEAD；应使用本地 `main`。
- ❌ 以为本地新分支会自动出现在 GitHub —— 必须第一次 `git push -u origin <branch>`。
- ❌ Spring Boot 3 使用 Boot 2 MyBatis-Plus starter 或混用 WebFlux/阻塞 JDBC —— 后续禁止。
- ❌ PowerShell 中不加引号传 `mvn -Dmaven=3.9.11` —— 参数会被拆分，应使用 `"-Dmaven=3.9.11"`。

## 4. 精确锚点与下一步（Next Immediate Steps）
- **核心相关文件**:
  - `AGENTS.md`（需求、分支、测试、中文 Commit、PR、自审和交接规范）
  - `apps/core-api/.mvn/settings.xml`（公共镜像，当前新增未提交）
  - `apps/core-api/.mvn/maven.config`（两行指定项目 settings）
  - `apps/core-api/pom.xml`（Java 21 / Spring Boot 3.4.13）
  - `apps/core-api/src/main/resources/application.yml`（虚拟线程、8080、优雅停机）
  - `apps/core-api/src/test/java/com/actionflow/core/gateway/HealthControllerIntegrationTest.java`
  - `README.md`（启动命令与项目级 Maven 配置说明）
  - `deploy/docker-compose.dev.yml`、`sql/init.sql`（下一轮数据库入口）
- **下一步动作（按顺序）**:
  1. 用户在 IDEA 选择项目 `.mvn/settings.xml`、Reload Maven；检查最终 `git status` 和完整 Diff，确认仅 README、HANDOFF 与两个 Maven 文件。
  2. 用户提交：`git add README.md docs/HANDOFF.md apps/core-api/.mvn/settings.xml apps/core-api/.mvn/maven.config`，再执行 `git commit -m "chore: 使用项目级公共 Maven 镜像"`。
  3. 用户执行 `git push -u origin chore/maven-public-settings`，在 GitHub 创建 PR，写明 effective-settings 与 1 个测试通过的证据，审查后合并并同步 main。
  4. 下一轮从最新 main 建 `feat/core-api-order-query`：创建本地 `.env`、按需启动 PG/Redis，复核表结构，接入 `mybatis-plus-spring-boot3-starter` 和 PostgreSQL，完成订单查询及正常/不存在/异常测试。
  5. 后续依次处理 JWT/RBAC、Python FastAPI `/health` 与 SSE、LangGraph/MCP/HITL、CI/CD；不得提前把多阶段塞进一个 PR。
