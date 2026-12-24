# ActionFlow-Agent

售后退款 / 工单审批 HITL 多 Agent 协同平台，以及轻量 Java AI / MCP 网关。

## Current phase

The `core-api` bootstrap is now available with Java 21, Spring Boot 3.4, virtual threads, a health endpoint and an HTTP integration test. Python and frontend implementations are added in later milestones.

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
