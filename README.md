# ActionFlow-Agent

售后退款 / 工单审批 HITL 多 Agent 协同平台，以及轻量 Java AI / MCP 网关。

## 当前阶段

`core-api` 已具备 Java 21、Spring Boot 3.4、虚拟线程、健康检查和基于 PostgreSQL 的订单查询能力。Python 与前端实现仍留在后续里程碑。

## Local prerequisites

- JDK 21 (`JAVA_HOME=D:\develop\jdk-21`)
- Maven 3.6.3+ (a Maven Wrapper will be introduced with `core-api`)
- Python 3.11+ and uv 0.14+
- Node.js 24 and pnpm 10
- Docker Desktop with WSL2 memory limited to 4GB
- IntelliJ IDEA 2023.3.1, using the **Microsoft OpenJDK 21** project SDK

## Repository layout

```text
apps/
  core-api/          Java 21 / Spring Boot modular monolith
  agent-engine/      FastAPI / LangGraph orchestration
  web/               SSE chat, HITL approvals and trace UI
deploy/              Local Compose; production deployment comes later
docs/                Architecture and handoff documentation
scripts/loadtest/    k6 / Locust benchmarks
sql/init.sql         PostgreSQL schema and demo seed data
```

## Run core-api

```powershell
cd apps/core-api
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

In another terminal:

```powershell
Invoke-RestMethod http://localhost:8080/health
```

Expected response:

```json
{
  "status": "UP",
  "service": "core-api"
}
```

### 查询订单

启动本地 PostgreSQL 后，为宿主机上的 `core-api` 设置连接参数（密码只写入本地 `.env` 或当前终端环境，不要提交）：

```powershell
$env:POSTGRES_JDBC_URL="jdbc:postgresql://127.0.0.1:5432/actionflow"
$env:POSTGRES_USER="actionflow"
$env:POSTGRES_PASSWORD="<local-dev-password>"
```

启动服务后查询演示订单：

```powershell
Invoke-RestMethod http://localhost:8080/api/orders/AF-DEMO-10001
```

订单不存在时返回 HTTP 404 和 `ORDER_NOT_FOUND`；数据库异常返回 HTTP 500 和通用 `INTERNAL_ERROR`，响应不包含 SQL、连接串或数据库内部错误。
### Maven repository settings

The `core-api` module includes `.mvn/settings.xml` and `.mvn/maven.config`, so Maven Wrapper uses the public Aliyun mirror without changing the developer's global Maven settings or requiring private repository credentials. In IDEA, select this file under **Build Tools → Maven → User settings file** when overriding the previous local settings.

## Start local middleware

Create a local `.env` from `.env.example`, then run:

```powershell
docker compose --env-file .env -f deploy/docker-compose.dev.yml up -d
docker compose --env-file .env -f deploy/docker-compose.dev.yml ps
```

PostgreSQL and Redis are bound to `127.0.0.1` only. The SQL initialization script runs only for a new PostgreSQL volume.

## Retrieval roadmap

The production baseline is PostgreSQL + pgvector. Elasticsearch and Milvus will be added as optional local learning profiles for BM25, vector recall, RRF fusion and benchmark comparisons; they will not be deployed on the 2C2G production server.
