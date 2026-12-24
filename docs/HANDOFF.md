# Session Handoff

- **更新时间**: 2026-12-23 23:30
- **当前目标**: 从 0 搭建 `ActionFlow-Agent`（售后退款/工单审批 HITL 多 Agent 平台 + Java AI/MCP 网关），先完成可运行的本地工程基线，再逐步补齐 AI 工程化、检索学习和 CI/CD。
- **来源锚点**: GitHub `https://github.com/hartao/actionflow-agent`；分支 `main`；来源会话 `75a5f267-397a-49e4-bcd2-0f179619c07f`

## 1. 当前精确状态（Verified State）
- **文件/Git 状态**:
  - 已初始化本地 Git 并配置 `origin=https://github.com/hartao/actionflow-agent.git`；首个基线提交使用 GitHub noreply 邮箱。
  - 新增 `.gitignore`、`.gitattributes`、`.env.example`、`README.md`、`deploy/docker-compose.dev.yml`、`sql/init.sql`、`docs/ARCHITECTURE.md`。
  - 已建立 `apps/core-api`、`apps/agent-engine`、`apps/web`、`.github/workflows`、`scripts/loadtest` 等目录；尚无业务源码。
  - 本地 `.env` 已生成随机 PostgreSQL/Redis 密码，已被 `.gitignore` 排除，不得提交或打印。
  - `.idea/misc.xml` / `.idea/compiler.xml` 指定 Java 21；IDEA 全局 SDK `Microsoft OpenJDK 21` 已写入 2023.3.1 的 `jdk.table.xml`。
- **工具与运行环境**:
  - JDK：`D:\develop\jdk-21`，Microsoft OpenJDK `21.0.13.1`；用户级 `JAVA_HOME` 已指向该目录。
  - uv：`0.14.0`，位于 `D:\python\envs\py311\Scripts`；已创建 `apps/agent-engine/.venv`，验证 Python `3.11.17`。
  - IDEA：使用 2023.3.1 Ultimate，SDK home 为 `D:/develop/jdk-21`；低内存参数为 Xmx1024m/CodeCache256m，已排除 `.venv/node_modules/dist/target` 索引并禁用 MarsCode/Qoder/CalEx AI 插件。
  - `C:\Users\32022\.wslconfig` 已配置 `[wsl2] memory=4GB`；`docker info` 验证 Docker 29.1.3、内存约 3.82GB。
  - 容器 `actionflow-dev-postgres-1` 与 `actionflow-dev-redis-1` 保持运行且均为 healthy，仅绑定 `127.0.0.1`。
- **已验证结果**:
  - `docker compose ... config --quiet` 通过；`git diff --check` 通过。
  - PostgreSQL `16.16`、pgvector `1.0.0`；当前创建 7 张表（6 张业务/知识库表 + `audit_tool_calls`），含 HNSW/GIN/唯一与部分唯一索引。
  - 种子数据：订单 `AF-DEMO-10001`，政策 chunk 2 条；演示用户无可用登录密码。
  - Redis `PING` 返回 `PONG`；`maxmemory=67108864`，策略 `allkeys-lru`；SET/GET/DEL 实测通过。
  - Maven 已通过用户级 `JAVA_HOME` 验证使用 Java 21。
- **未解决报错/阻塞**:
  - 系统级 PATH 仍保留旧 Java 17 项；管理员环境变量修改被当前工具权限策略拒绝。模拟新终端时 `java` 先命中 `D:\develop\jdk\bin`（17.0.8），但 Maven/IDEA 已使用 21。
  - 需要用户通过 Windows 管理员界面把系统 `JAVA_HOME` 改为 `D:\develop\jdk-21`，并将 `D:\develop\jdk-21\bin` 放到系统 Path 顶部，移除/下移旧 Java 项。
  - OpenAI 兼容中转站的 chat、tool_calling、embeddings 尚未实测；`policy_chunks.embedding` 暂定为 `vector(1536)`，模型维度不同则须在写入向量前迁移。

## 2. 关键决策与原因（Decisions & Why）
- **核心栈**: Java 21 + Spring MVC + 虚拟线程 + `mybatis-plus-spring-boot3-starter`；Python 3.11 + uv + FastAPI + LangGraph；PostgreSQL 16/pgvector + Redis 7。
- **检索学习路线**: PostgreSQL 是政策真相源、生产基线和降级路径；后续以可选本地 Compose Profiles 加 ES（BM25/中文检索）与 Milvus（向量召回），再做 RRF 与统一 Eval。
- **为什么不在生产同上 ES/Milvus**: 腾讯云 2C2G 无法承载；学习组件只作派生索引，检索不完整或低置信度必须转人工，禁止自动退款。
- **本阶段范围**: 只做骨架与 PG/Redis；Nginx、Langfuse、TCR、GitHub Actions、云端部署、ES/Milvus 均留到对应阶段。
- **硬性环境约束**: 本机 Docker 默认只跑 PG/Redis，WSL 4GB；Java/Python 宿主机调试；服务器必开 Swap，只能 `docker compose pull && up -d`，禁止服务器编译。
- **合规**: 个人项目不得冒充公司经历；不得上传公司源码、客户信息或未脱敏材料；密钥仅留本地 `.env`。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）
- ❌ 在 2C2G 上拆多 JVM、自建重型 Langfuse、同时部署 ES/Milvus —— 内存风险不可接受。
- ❌ Boot 3 使用 `mybatis-plus-boot-starter` 或混用 WebFlux/JDBC —— 分别存在依赖不兼容与 EventLoop 阻塞问题。
- ❌ 当前会话通过 winget 下载 JDK/uv —— 下载长时间停滞；JDK 改用签名校验后的微软 MSI 管理提取，uv 通过清华 PyPI 镜像安装成功。
- ❌ 普通权限直接安装微软 JDK MSI —— 返回 1603；已通过 `msiexec /a` 提取到用户可写目录解决。
- ❌ 再次尝试当前工具的提权命令修改系统 PATH —— 会被策略拒绝；由用户在管理员界面完成，不要绕过。

## 4. 精确锚点与下一步（Next Immediate Steps）
- **核心相关文件**:
  - `deploy/docker-compose.dev.yml`（本地 PG/Redis、健康检查、仅回环地址暴露）
  - `sql/init.sql`（表约束、部分唯一索引、pgvector 与种子数据）
  - `docs/ARCHITECTURE.md`（双模式检索及分阶段决策）
  - `.env.example`（环境变量模板，不含真实密钥）
  - `README.md`（目录与本地启动命令）
- **下一步动作（按顺序）**:
  1. 用户在管理员界面完成系统 Java PATH 清理；重开终端验证 `java -version`、`javac -version`、`mvn -version` 全部为 21。
  2. 用户自测 OpenAI 兼容中转站 `chat/completions`、`tool_calling`、`/v1/embeddings`，结果写入本地 `.env`，不提交密钥。
  3. 搭建 `apps/core-api`：Boot 3 + Java 21 + Maven Wrapper，先跑通 `/health`、JWT 登录和订单查询，并复核当前表设计。
  4. 搭建 `apps/agent-engine`：基于已有 `.venv` 和 uv 建 `pyproject.toml`，先跑通 `/health` 与单轮 SSE，再接 Checkpointer/MCP/HITL。
  5. 核心链路可运行后，分别增加 ES/Milvus 学习 Profile、Outbox 同步、RRF 与检索指标对比；最后处理 Nginx、Langfuse、TCR 和云端部署。
