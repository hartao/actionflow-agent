# Session Handoff

- **更新时间**: 2027-01-02 18:18
- **当前目标**: 完成 GHCR + Docker Compose 的 2C2G 生产部署 PR，先本地验证，再指导用户推送镜像和部署到腾讯云。
- **来源锚点**: 当前分支 `chore/production-deployment`；基点 `ffb6252`（Web trace PR #30）；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）
- **部署文件**: 新增 `.dockerignore`、两个 Dockerfile、`deploy/docker-compose.prod.yml`、`deploy/.env.production.example`、`docs/DEPLOYMENT.md`，README 和 ARCHITECTURE 已同步。
- **镜像**: core-api 使用 Maven 多阶段构建和 JRE 非 root 运行；agent-engine 使用 Python 3.11/uv.lock、非 dev 依赖和非 root 运行。服务器只拉取镜像。
- **Python 配置**: `AGENT_ENGINE_HOST/PORT` 可配置，生产容器监听 0.0.0.0；`_env_file_path()` 向上查找 .env，容器无文件时安全回退，已通过容器实测。
- **生产账号**: `ProductionAccountService` 在同一事务创建 ADMIN 人类账号与 APPROVER 服务账号，已有账号不重置；`ProductionAccountInitializer` 仅 bootstrap Profile 执行并关闭上下文。
- **Compose**: 四服务、内部服务名、健康检查、512/384/384/96MB 内存上限、日志上限、数据卷；只有 core-api 发布端口，Python/PG/Redis 不发布。
- **已验证结果**:
  - 两个 Docker 镜像实际构建成功；Windows Maven Wrapper 的 CRLF 已在 Dockerfile 规范化。
  - Java clean package：84 passed、0 failed、0 skipped；Python pytest：81 passed。
  - 生产 Compose `config --quiet` 通过；独立生产模拟四容器均 healthy。
  - bootstrap 创建 prod-admin/agent-service 后正常退出；prod-admin 登录成功，重启 core-api 后原密码仍有效。
  - AF-DEMO-10001 查询正常；政策问答返回 OK/VECTOR；低置信度受控退款通过服务账号创建复核工单。
  - OpenAI 实测 chat/tool_calling=true、BGE-M3 embedding=1024；2 个政策片段生成向量成功。
  - 两个镜像均验证不存在 `/app/.env`；测试容器和独立测试卷已清理，原开发 PG/Redis 保持 healthy。
- **未做**: 尚未推送 GHCR、未修改云服务器、未开放公网端口、未配置域名/HTTPS。生产上线前安全限制仍按文档执行。

## 2. 关键决策与原因（Decisions & Why）
- **GHCR + 腾讯镜像源**: 服务器实测 GHCR 405（网络通）、腾讯镜像源 200；Docker Hub 超时，采用可行渠道。
- **一次性 bootstrap**: 新库没有可登录用户，dev initializer 不可用于生产；新流程不覆盖已有账号，避免重启重置密码。
- **私有演示边界**: 当前无域名，8080 仅允许用户公网 IP；公开生产前仍需 HTTPS、限流、撤销/刷新、订单归属与监控。
- **小 PR**: 只做部署配置、启动兼容和生产账号，不改订单/退款/Agent 业务规则，不加入 Nginx/MQ/ES/Milvus。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）
- ❌ 直接复制本地 dev Compose/.env 上云 —— 使用 127.0.0.1、dev 初始化且没有应用镜像。
- ❌ 在 2C2G 服务器 Maven/Docker 构建 —— 构建内存不可控，本地/CI 构建，服务器只拉取。
- ❌ Python 容器继续只监听 127.0.0.1 —— Java 容器无法访问，生产需 0.0.0.0 且不发布公网端口。
- ❌ 每次启动重置生产账号密码 —— ProductionAccountService 对已有账号直接跳过。
- ❌ Windows Maven Wrapper 直接执行 —— CRLF 导致 mvnw not found，Dockerfile 已 sed 换行并 chmod。

## 4. 精确锚点与下一步（Next Immediate Steps）
- **核心文件**: `apps/*/Dockerfile`；`deploy/docker-compose.prod.yml`；`deploy/.env.production.example`；`ProductionAccountService/Initializer`；`docs/DEPLOYMENT.md`。
- **下一步**:
  1. 检查最终 Diff，提交 `chore(deploy): 新增 GHCR 与生产 Compose 部署方案`，推送建 PR，CI 通过后按用户授权合并。
  2. 从最新 main 构建 1.0.0 镜像，使用 PAT 通过 stdin 登录 GHCR 并推送；不在聊天或文件中写入 PAT。
  3. 引导用户上传 Compose/init.sql/.env，安装 Docker、配置腾讯镜像源、bootstrap、生成向量、验证页面与云安全组。
