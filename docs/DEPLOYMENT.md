# 生产部署手册（GHCR + 2C2G Ubuntu）

## 1. 部署边界与拓扑

- 本地电脑或 CI 构建镜像；云服务器只拉取并运行，禁止在 2C2G 服务器执行 Maven/Docker 构建。
- GHCR 保存 core-api 与 agent-engine 镜像；腾讯云镜像源用于 Docker Hub 基础镜像加速。
- 公网只开放 core-api:8080；agent-engine、PostgreSQL、Redis 仅在 Compose 内网访问。
- 前端静态资源已打入 core-api，不需要 Node、Nginx 或额外前端进程。
- 当前版本先用于受限 IP 的私有演示。公开生产使用前仍需 HTTPS、登录限流、令牌撤销/刷新、订单归属校验和监控告警。

```text
浏览器 → core-api:8080 → agent-engine:8000
                  └────→ PostgreSQL:5432 / Redis:6379（内网）
```

## 2. 本地构建并推送 GHCR

### 2.1 前置条件

- 当前提交已通过 Java/Python 测试并合并到 main。
- 本机 Docker 可用。
- GitHub PAT 具有 `write:packages`。不要把 PAT 写入命令、`.env` 或聊天记录。

在仓库根目录执行：

```powershell
docker login ghcr.io -u hartao --password-stdin
```

命令会等待输入 PAT，输入时不会回显。随后构建：

```powershell
docker build -f apps/core-api/Dockerfile -t ghcr.io/hartao/actionflow-core-api:1.0.0 .
docker build -f apps/agent-engine/Dockerfile -t ghcr.io/hartao/actionflow-agent-engine:1.0.0 .
```

推送：

```powershell
docker push ghcr.io/hartao/actionflow-core-api:1.0.0
docker push ghcr.io/hartao/actionflow-agent-engine:1.0.0
```

若镜像为私有，服务器需要具有 `read:packages` 的 PAT 登录 GHCR；公共镜像不需要服务器登录。`.dockerignore` 必须排除 `.env`、`.venv`、`target` 和本地密钥。

## 3. 云服务器准备（Ubuntu 22.04）

### 3.1 安装 Docker

```bash
sudo apt update
sudo apt install -y docker.io docker-compose-v2
sudo systemctl enable --now docker
```

验证：

```bash
sudo docker --version
sudo docker compose version
```

### 3.2 配置腾讯云镜像加速

新服务器可写入如下配置；已有 daemon.json 时应合并而不是覆盖其他配置：

```bash
sudo mkdir -p /etc/docker
sudo tee /etc/docker/daemon.json > /dev/null <<'JSON'
{
  "registry-mirrors": ["https://mirror.ccs.tencentyun.com"]
}
JSON
sudo systemctl restart docker
```

### 3.3 创建部署目录

```bash
sudo mkdir -p /opt/actionflow
sudo chown -R "$USER:$USER" /opt/actionflow
cd /opt/actionflow
```

从本地仓库上传三个文件：

```powershell
scp deploy/docker-compose.prod.yml ubuntu@<SERVER_IP>:/opt/actionflow/docker-compose.prod.yml
scp sql/init.sql ubuntu@<SERVER_IP>:/opt/actionflow/init.sql
scp deploy/.env.production.example ubuntu@<SERVER_IP>:/opt/actionflow/.env
```

在服务器编辑 `.env`：

```bash
cd /opt/actionflow
chmod 600 .env
nano .env
```

至少替换：

- 两个 GHCR 镜像版本。
- PostgreSQL、Redis、JWT 的新的随机密钥。
- `CORE_API_USERNAME/PASSWORD` 对应的 Python 服务账号。
- OpenAI 兼容地址、模型、密钥与实测 embedding 维度。
- `CORE_API_BIND_ADDR=0.0.0.0` 才能通过服务器 IP 访问；云安全组仍需限制来源 IP。

生产地址必须保持为 Docker 服务名：`postgres`、`core-api`、`agent-engine`，不能改成 `127.0.0.1`。

## 4. 拉取镜像并初始化

### 4.1 拉取镜像并启动依赖

```bash
cd /opt/actionflow
docker compose --env-file .env -f docker-compose.prod.yml pull
docker compose --env-file .env -f docker-compose.prod.yml up -d postgres redis agent-engine
docker compose --env-file .env -f docker-compose.prod.yml ps
```

`agent-engine` 健康检查只验证 Python 自身；Java 尚未启动时，不要提前执行需要 Java 的工具调用。

### 4.2 一次性创建生产账号

在 `.env` 临时填写以下四个变量：

```dotenv
APP_BOOTSTRAP_ADMIN_USERNAME=prod-admin
APP_BOOTSTRAP_ADMIN_PASSWORD=<12到72字节的新管理员密码>
APP_BOOTSTRAP_SERVICE_USERNAME=agent-service
APP_BOOTSTRAP_SERVICE_PASSWORD=<与CORE_API_PASSWORD相同的新服务密码>
```

执行：

```bash
docker compose --env-file .env -f docker-compose.prod.yml \
  run --rm -e SPRING_PROFILES_ACTIVE=bootstrap core-api
```

预期日志：`Production account bootstrap completed; existing accounts were preserved`。

- 人类管理员角色为 ADMIN，Python 服务账号角色为 APPROVER。
- 两个账号在同一事务创建，已有账号不会重置密码或角色。
- 成功后从 `.env` 删除这四个初始化变量，避免长期保留高权限初始化凭据。

### 4.3 启动完整服务

```bash
docker compose --env-file .env -f docker-compose.prod.yml up -d
docker compose --env-file .env -f docker-compose.prod.yml ps
```

预期四个服务均 healthy/running。若 core-api 健康检查尚未通过，先看日志而不是反复删除容器或数据卷。

### 4.4 初始化政策向量

先探测 OpenAI 兼容端点：

```bash
docker compose --env-file .env -f docker-compose.prod.yml \
  run --rm agent-engine python -m agent_engine.rag.openai_probe
```

再生成缺失的政策向量：

```bash
docker compose --env-file .env -f docker-compose.prod.yml \
  run --rm agent-engine python -m agent_engine.rag.embed_policies
```

向量维度必须与 `policy_chunks.embedding` 一致，否则应停止并修正模型或迁移方案，不能静默写错表结构。

## 5. 验证

```bash
curl http://127.0.0.1:8080/health
docker compose --env-file .env -f docker-compose.prod.yml logs --tail=100 core-api
docker compose --env-file .env -f docker-compose.prod.yml logs --tail=100 agent-engine
```

预期健康响应：`{"status":"UP","service":"core-api"}`。

云安全组只放行：

- 22：仅你的管理 IP。
- 8080：仅你的访问 IP。
- 8000/5432/6379：不对公网开放。

浏览器访问：`http://<SERVER_IP>:8080/`，使用刚创建的 `prod-admin` 登录。页面应包含政策咨询、订单与退款、审批工作台、受控退款和审计追踪。

新数据库不包含本地手工创建的订单、退款、审批或审计记录；`sql/init.sql` 只在全新 PostgreSQL 数据卷执行。

## 6. 升级与回滚

升级时在本地/CI 构建并推送新版本，例如 `1.0.1`，修改服务器 `.env` 的两个镜像版本：

```bash
docker compose --env-file .env -f docker-compose.prod.yml pull
docker compose --env-file .env -f docker-compose.prod.yml up -d
docker compose --env-file .env -f docker-compose.prod.yml ps
```

回滚时将 `.env` 改回上一版本（例如 `1.0.0`），再执行相同 pull/up。不要在服务器重新构建。

数据库结构变更不能直接依赖回滚镜像处理；必须单独评估迁移和备份。

## 7. 数据备份与日志

```bash
mkdir -p /opt/actionflow/backups
docker compose --env-file .env -f docker-compose.prod.yml \
  exec -T postgres pg_dump -U actionflow -d actionflow \
  | gzip > /opt/actionflow/backups/actionflow-$(date +%Y%m%d-%H%M%S).sql.gz
```

不要将备份上传到公共仓库。容器日志已由 Compose 限制为每个文件 10MB、最多 3 个文件。

## 8. 常见故障

| 现象 | 优先检查 |
| --- | --- |
| 拉取镜像超时 | GHCR/腾讯云镜像源网络、镜像名称和权限 |
| Java 容器退出 | JWT_SECRET、数据库地址/账号、生产 Profile 和日志 |
| Python 健康但 Java 调不到它 | `AGENT_ENGINE_HOST=0.0.0.0`、内部服务名、日志 |
| 页面能打开但登录失败 | 是否执行 bootstrap、用户名、服务账号是否被误用 |
| 政策检索一直转人工 | OpenAI 配置、向量维度、embed_policies 是否执行 |
| 升级后数据“丢失” | 是否误用新卷或执行过 `down -v`，立即停止破坏性操作 |

禁止通过删除数据库卷来掩盖启动错误。
