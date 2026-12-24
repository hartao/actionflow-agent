# Session Handoff

- **更新时间**: 2026-12-24 14:20
- **当前目标**: 以真实分支/测试/PR 流程开发 ActionFlow-Agent；当前完成 Java `core-api` 启动骨架与健康检查，等待用户审查合并 PR #2。
- **来源锚点**: 分支 `feat/core-api-bootstrap`；PR `https://github.com/hartao/actionflow-agent/pull/2`；当前代码提交 `45a15c5`

## 1. 当前精确状态（Verified State）
- **文件/Git 状态**:
  - 当前开发目录为 `D:\ActionFlow-Agent`；旧对话工作区也已同步远程 `main`，但后续开发统一使用 D 盘克隆。
  - `main` 已合并 PR #1：`4fc940f docs: 建立协作开发与提交流程规范`，根目录 `AGENTS.md` 是长期协作规范。
  - PR #2 分支基于最新 `4fc940f`，已提交并推送 `45a15c5 feat(core-api): 添加服务启动骨架与健康检查`。
  - 新增 `apps/core-api/pom.xml`、Maven Wrapper、启动类、`gateway/HealthController`、不可变 `HealthResponse`、`application.yml` 和 HTTP 集成测试；README 已增加启动说明。
  - 尚未接入数据库、JWT、订单业务、Python Agent 或前端；这些属于后续独立 PR。
- **已验证结果**:
  - `.\mvnw.cmd test`：Spring Boot 3.4.13 / Java 21.0.13.1 启动成功，1 个测试通过，0 失败、0 错误。
  - `.\mvnw.cmd -DskipTests package` 构建成功，生成可运行 Jar。
  - 实际以 `-Xmx256m` 启动 Jar，`GET http://127.0.0.1:8080/health` 返回 HTTP 200：`{"status":"UP","service":"core-api"}`；随后已优雅关闭。
  - `mvnw` 已设置 Git `100755`；暂存检查无 `.env`、`.idea`、`target`、常见 Token 格式，`git diff --cached --check` 通过。
- **环境状态**:
  - JDK `D:\develop\jdk-21`；uv 0.14.0；Python 虚拟环境 `apps/agent-engine/.venv` 为 Python 3.11.17。
  - IDEA 2023.3.1 已安装匹配版本 Python 插件；低内存参数 Xmx1024m/CodeCache256m；MarsCode/Qoder/CalEx 已禁用。
  - 新克隆的 `.env` 尚未创建，Docker 当前未启动；做数据库 PR 时再按需配置和启动。
- **未解决事项**:
  - PR #2 尚未由用户审查和 Squash Merge，不得直接合并。
  - GitHub Actions CI 尚未接入，目前只能提供本地测试证据。
  - OpenAI 兼容中转站的 chat/tool_calling/embeddings 尚未实测。

## 2. 关键决策与原因（Decisions & Why）
- **小垂直切片**: PR-001 只包含健康检查，不混入 JWT/数据库 —— 先建立可编译、可运行、可测试的反馈闭环。
- **提交规范**: 保留 Conventional Commit 类型前缀，标题说明统一中文；每个变更均走分支、测试、Diff、自审、PR、用户确认后合并。
- **技术边界**: Java 独占订单/退款/审批事务；Python 负责 LangGraph/RAG/MCP 适配，通过受控 API 调用 Java，不直接写业务表。
- **检索路线**: PostgreSQL 是政策真相源与生产基线；ES/Milvus 仅后续本地学习 Profile，不进入 2C2G 生产环境。
- **资源约束**: 本机 Docker 默认只跑 PG/Redis，WSL 4GB；Java/Python 宿主机运行；服务器只拉取镜像，禁止 Maven/Docker 构建。
- **安全**: `.env` 和密钥不得提交；个人项目不得加入公司源码、客户信息或未脱敏材料。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）
- ❌ Spring Boot 3 使用 `mybatis-plus-boot-starter` 或混用 WebFlux/阻塞 JDBC —— 分别存在依赖不兼容与 EventLoop 阻塞问题。
- ❌ 在 2C2G 上拆多 JVM、自建重型 Langfuse、同时部署 ES/Milvus —— 内存不可接受。
- ❌ PowerShell 中不传引号执行 `mvn -Dmaven=3.9.11` —— 参数会被拆分；需使用 `"-Dmaven=3.9.11"`。
- ❌ 修改 IDEA 参数后不强杀主进程 —— 避免未保存内容丢失；正常重启后生效。

## 4. 精确锚点与下一步（Next Immediate Steps）
- **核心相关文件**:
  - `AGENTS.md`（所有迭代的开发流程与 Definition of Done）
  - `apps/core-api/pom.xml`（Java 21 / Boot 3.4.13 / Web + Test）
  - `apps/core-api/src/main/resources/application.yml`（虚拟线程、8080、优雅停机）
  - `apps/core-api/src/main/java/com/actionflow/core/gateway/HealthController.java`
  - `apps/core-api/src/test/java/com/actionflow/core/gateway/HealthControllerIntegrationTest.java`
  - `README.md`（启动与健康验证命令）
- **下一步动作（按顺序）**:
  1. 用户在 PR #2 审查 Files changed 和测试证据，确认后 Squash Merge，合并标题使用中文。
  2. 本地切回 `main` 并 `git pull --ff-only`，清理已合并功能分支。
  3. PR-002：创建本地 `.env`、按需启动 PG/Redis，接入 MyBatis-Plus Boot3 starter 与 PostgreSQL，完成订单查询及测试；先复核 `sql/init.sql`。
  4. PR-003：JWT 登录和 RBAC；随后再开始 Python FastAPI `/health` 与单轮 SSE。
  5. 核心链路后补充 CI、OpenAI 中转站自测、LangGraph/MCP/HITL，以及 ES/Milvus 学习模块。
