# ActionFlow-Agent

售后退款 / 工单审批 HITL 多 Agent 协同平台，以及轻量 Java AI / MCP 网关。

## 当前阶段

`core-api` 已具备 Java 21、Spring Boot 3.4、虚拟线程、健康检查、PostgreSQL 订单/退款查询、确定性资格评估、幂等退款申请和人工审批，以及基于 `sys_user`、BCrypt 和短期 JWT 的登录鉴权。Python `agent-engine` 已增加只读 Fast Path、PostgreSQL 政策检索、只读 LangGraph Agent Path、轻量 Harness、受控退款申请、动态工具 Top-K、脱敏评测数据集和离线消融报告；`core-api` 已增加可选退款 Outbox、统一 Agent 查询网关和只读节点级 SSE，并已增加最小中文 Web/HITL 页面。

## Production deployment

生产部署使用 GHCR 和 Docker Compose，2C2G 服务器只拉取镜像，不执行 Maven 或 Docker 构建。完整步骤见 [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md)。部署文件为 `apps/*/Dockerfile`、`deploy/docker-compose.prod.yml` 和 `deploy/.env.production.example`。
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

### 登录与角色鉴权

`/health` 和 `POST /api/auth/login` 公开；`/api/orders/**` 要求 `ADMIN`、`APPROVER` 或 `VIEWER` 任一角色。JWT 默认有效期 15 分钟，密钥至少为 32 个 UTF-8 字节。

本地 `.env` 可设置以下值，生产环境不得启用开发管理员初始化：

```dotenv
JWT_SECRET=<local-random-secret-at-least-32-bytes>
SPRING_PROFILES_ACTIVE=dev
APP_BOOTSTRAP_ADMIN_USERNAME=local_admin
APP_BOOTSTRAP_ADMIN_PASSWORD=<local-admin-password-12-to-72-bytes>
```

启动服务后登录（示例密码使用占位符，不要提交真实值）：

```powershell
$body = @{ username = "local_admin"; password = "<local-admin-password>" } | ConvertTo-Json
$login = Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/auth/login -ContentType "application/json" -Body $body
$headers = @{ Authorization = "Bearer $($login.accessToken)" }
```

`GET /api/auth/me` 使用同一 `Authorization` 请求头返回当前用户和角色。无令牌或令牌无效返回 401，角色不足返回 403；错误密码和禁用用户统一返回 `INVALID_CREDENTIALS`，不暴露用户是否存在。

当前不包含刷新令牌、主动撤销、登录限流或跨用户订单归属校验。禁用用户后，已签发令牌最多仍在剩余有效期内可用；对外部署前必须补充相应安全能力。

### 查询订单

启动本地 PostgreSQL 后，为宿主机上的 `core-api` 设置连接参数（密码只写入本地 `.env` 或当前终端环境，不要提交）：

```powershell
$env:POSTGRES_JDBC_URL="jdbc:postgresql://127.0.0.1:5432/actionflow"
$env:POSTGRES_USER="actionflow"
$env:POSTGRES_PASSWORD="<local-dev-password>"
```

完成登录并设置 `$headers` 后查询演示订单：

```powershell
Invoke-RestMethod http://localhost:8080/api/orders/AF-DEMO-10001 -Headers $headers
```

订单不存在时返回 HTTP 404 和 `ORDER_NOT_FOUND`；数据库异常返回 HTTP 500 和通用 `INTERNAL_ERROR`，响应不包含 SQL、连接串或数据库内部错误。

### 查询退款进度

使用登录后设置的同一 `$headers` 查询指定订单的退款进度：

```powershell
Invoke-RestMethod http://localhost:8080/api/orders/AF-DEMO-10001/refunds -Headers $headers
```

订单存在但没有退款时返回 200 和空列表；订单不存在时返回 404 `ORDER_NOT_FOUND`。多条退款按创建时间和主键倒序返回，响应不包含幂等请求哈希或客户引用。本接口只读，不代表退款申请、审批或执行能力已经实现。

### 退款资格确定性评估

使用同一 `$headers` 调用只读评估接口：

```powershell
Invoke-RestMethod http://localhost:8080/api/orders/AF-DEMO-10001/refund-eligibility -Headers $headers
```

接口只计算、不写退款单。`ELIGIBLE` 表示通过当前确定性基线，`REJECTED` 表示确定性拒绝，`REVIEW_REQUIRED` 表示必须转人工。规则包括订单已完成、签收后七天内（截止时刻包含在内）、CNY 币种、剩余可退金额和自动审批上限。缺少或异常签收时间不会自动通过。

剩余可退金额等于订单总额减去已成功及处理中退款占用的金额；默认自动审批上限为 500 CNY，可通过 `REFUND_AUTO_APPROVAL_LIMIT` 调整。后续退款申请仍必须重新执行这些 Java 规则，不能信任模型给出的金额或资格结论。

已有本地数据库增加 `delivered_at` 时，按 `sql/migrations/README.md` 执行迁移；不要只修改 `init.sql` 或删除数据卷。

### 提交退款申请（ID-Only）

`POST /api/refunds` 只允许 `ADMIN` 或 `APPROVER`。请求只传业务编号和枚举，不传金额或资格结论：

```powershell
$application = @{
    orderNo = "AF-DEMO-10001"
    reasonCode = "SEVEN_DAY_NO_REASON"
    requestId = [guid]::NewGuid().ToString()
} | ConvertTo-Json

Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/refunds -Headers $headers -ContentType "application/json" -Body $application
```

Java 在事务内重新执行政策评估并写入结果：`ELIGIBLE` 创建 `APPROVED` 但不执行，`REVIEW_REQUIRED` 创建 `PENDING_APPROVAL`，`REJECTED` 只保存拒绝结果。相同 `requestId` 和相同内容重放原响应；相同 `requestId` 携带不同内容返回 409。额外传入 `amount`、`eligible` 等字段返回 400。

相同请求通过 PostgreSQL 事务咨询锁串行化，同订单申请通过订单行锁重新计算额度，避免并发重复或超额退款。退款执行和人工审批仍属于后续里程碑。

### 人工审批

`REVIEW_REQUIRED` 的退款申请会在同一事务中创建 `approval_tickets`，响应中的 `approvalTicketNo` 用于后续审批。

使用 `ADMIN` 或 `APPROVER` 查询待审批工单：

```powershell
Invoke-RestMethod "http://localhost:8080/api/approval-tickets?status=PENDING" -Headers $headers
```

提交审批决定：

```powershell
$decision = @{ decision = "APPROVE"; decisionReason = "Manual review completed" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/approval-tickets/<ticket-no>/decision" -Headers $headers -ContentType "application/json" -Body $decision
```

`decision` 支持 `APPROVE` 或 `REJECT`，`decisionReason` 必填。审批人取自当前 JWT 用户，不从请求体读取。工单与退款在同一事务中更新为 `APPROVED` 或 `REJECTED`，重复或并发审批返回 409 `APPROVAL_STATE_CONFLICT`。`APPROVED` 仍不代表已经执行退款。

### Maven repository settings

The `core-api` module includes `.mvn/settings.xml` and `.mvn/maven.config`, so Maven Wrapper uses the public Aliyun mirror without changing the developer's global Maven settings or requiring private repository credentials. In IDEA, select this file under **Build Tools → Maven → User settings file** when overriding the previous local settings.

## Run agent-engine Fast Path

`agent-engine` 使用 Python 3.11 和 uv。先在根目录 `.env` 配置 Java 地址和内部认证，再启动依赖：

```powershell
cd apps/agent-engine
uv sync --dev
.\.venv\Scripts\python.exe -m pytest -q
.\.venv\Scripts\python.exe -m agent_engine.run
```

`CORE_API_USERNAME/CORE_API_PASSWORD` 本地可使用 dev 管理员；生产应改用独立服务账号。也可配置 `CORE_API_ACCESS_TOKEN`，但静态 Token 到期后不能自动刷新。FastAPI 当前只绑定 `127.0.0.1`，不是面向公网的独立网关。

确定性查询示例：

```powershell
$query = @{ intent = "ORDER_STATUS"; orderNo = "AF-DEMO-10001" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/fast-path/query -ContentType "application/json" -Body $query

$query = @{ intent = "REFUND_PROGRESS"; orderNo = "AF-DEMO-10001" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/fast-path/query -ContentType "application/json" -Body $query
```

Fast Path 只调用 Java 订单/退款只读接口，不调用 LLM、不进入 ReAct，也不注册退款写工具。Python 会缓存短期 JWT，并在 401 时通过登录刷新一次；Java 业务错误保持状态码和错误码，连接失败统一返回脱敏 503。

## Start local middleware

Create a local `.env` from `.env.example`, then run:

```powershell
docker compose --env-file .env -f deploy/docker-compose.dev.yml up -d
docker compose --env-file .env -f deploy/docker-compose.dev.yml ps
```

PostgreSQL and Redis are bound to `127.0.0.1` only. The SQL initialization script runs only for a new PostgreSQL volume.

## Policy retrieval

已通过真实 OpenAI 兼容中转站验证 chat、tool_calling 和 embeddings；当前 embedding 模型为 `BGE-M3`，实测维度为 **1024**，`policy_chunks.embedding` 已对齐为 `vector(1024)`。密钥和中转站地址只保存在本地 `.env`。

运行连通性探测（只输出状态和维度）：

```powershell
cd apps/agent-engine
.\.venv\Scripts\python.exe -m agent_engine.rag.openai_probe
```

为缺少向量的政策片段生成 embedding：

```powershell
.\.venv\Scripts\python.exe -m agent_engine.rag.embed_policies
```

调用政策检索：

```powershell
$body = @{ query = "签收后七天可以退货吗"; topK = 3 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/retrieval/query -ContentType "application/json" -Body $body
```

`VECTOR` 表示向量相似度达到阈值（默认 0.65）；embedding 不可用或向量低分时，使用政策编码＋参数化中文关键词匹配作为 `KEYWORD_FALLBACK`。没有可靠结果时返回 `REVIEW_REQUIRED`，不得继续自动退款。embedding 维度不匹配会单独返回 `EMBEDDING_DIMENSION_MISMATCH`，不会被关键词结果掩盖。

新库使用更新后的 `sql/init.sql`；已有库按 `sql/migrations/README.md` 执行 `20261227_align_policy_embedding_dimension.sql`。迁移遇到已有非空向量会失败，必须先备份并重新生成，不能静默删除向量。

## Read-only Agent Path

`POST /api/agent/query` 使用四个 LangGraph 节点：安全检查、政策检索、只读答案生成和人工暂停。图中不注册退款申请、审批或执行工具。`BLOCKED` 表示提示注入或写操作意图，`REVIEW_REQUIRED` 表示需要人工补充信息，`resumeRequired=true` 表示存在可恢复的 interrupt。

```powershell
$body = @{ query = "refund"; threadId = "demo-thread-1"; topK = 3 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/agent/query -ContentType "application/json" -Body $body
```

使用同一 `threadId` 恢复：

```powershell
$resume = @{ action = "RETRY"; query = "七天无理由退货" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/agent/threads/demo-thread-1/resume -ContentType "application/json" -Body $resume

# 也可以使用 {"action":"STOP"} 结束暂停。
```

PostgreSQL Checkpointer 自动创建 `checkpoints`、`checkpoint_blobs`、`checkpoint_writes`、`checkpoint_migrations` 四张表，只保存图状态。Windows 下请统一使用 `python -m agent_engine.run` 启动，入口通过 `asyncio:SelectorEventLoop` 兼容 psycopg 异步连接，不要直接使用默认 Proactor 模式。

当前注入检查是确定性规则基线，不等于完整 Prompt 注入防护；后续 Harness 还需补充工具白名单、步数、超时、审计和失败重试。

## Agent Harness core

`apps/agent-engine/harness/` 提供不依赖重框架的工具执行护栏：

- `ToolSpec`：工具名、Pydantic 输入模型、异步处理器、幂等标识和瞬时异常类型。
- `HarnessLimits`：最大逻辑步数、单次/总超时、最大重试次数和连续失败上限。
- `AgentHarness.execute()`：白名单检查、额外字段拒绝、超时截断、有限重试和状态返回。
- `ToolResult`：`SUCCEEDED/FAILED/BLOCKED`、trace_id、tool_call_id、错误码、尝试次数和耗时。
- `PostgresAuditRepository`：执行前写 STARTED，每次尝试后更新 SUCCEEDED/FAILED，未执行则直接写 BLOCKED。

重试只适用于“幂等工具＋声明的瞬时异常”，每次尝试使用新的 tool_call_id、共享同一 trace_id。异步处理器必须响应取消；不能取消的同步阻塞函数不能直接当作可硬截断的工具。

示例：

```python
result = await harness.execute("order", {"order_no": "AF-DEMO-10001"}, thread_id="demo-thread")
# result.status: SUCCEEDED / FAILED / BLOCKED
# 额外传入 amount 会返回 VALIDATION_FAILED，不执行底层工具。
```

本阶段只验证假工具和 PostgreSQL 审计，不把退款写工具接入 Agent。后续 guarded-refund 才会把 Java 写接口接入 Harness，并负责人工审批降级。

## Guarded refund application

`POST /api/guarded-refunds/apply` 将政策检索、Harness、Java 退款申请和人工复核串起来：

```powershell
$body = @{
    query = "七天无理由退货"
    orderNo = "AF-DEMO-10001"
    reasonCode = "SEVEN_DAY_NO_REASON"
    requestId = [guid]::NewGuid().ToString()
    topK = 3
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/guarded-refunds/apply -ContentType "application/json" -Body $body
```

处理规则：

- 检索低置信度：不调用退款，创建 `REVIEW_REQUIRED` 通用复核工单。
- Java 返回 `ELIGIBLE`：返回 `SUCCEEDED`，但不代表已经放款。
- Java 返回 `REVIEW_REQUIRED`：使用 Java 已创建的退款审批工单，不重复创建通用复核。
- Java 返回 `REJECTED`：返回 `REJECTED`，不重试。
- 工具超时、越权、校验失败或其他失败：创建通用人工复核；若复核也失败，明确返回 `REVIEW_CREATION_FAILED`。

`refund.apply` 明确禁止自动重试，包括超时后结果未知的情况；`approval.review` 通过 `traceId + toolCallId` 的确定性 ticket_no 保证幂等。每次申请使用独立 Harness，避免共享截止时间、步数和失败计数。

通用复核允许 `approval_tickets.refund_id = NULL`，不伪造退款单；已有退款审批仍锁定退款记录并走原状态机。已有库需执行 `sql/migrations/20261228_allow_generic_approval_reviews.sql`。

## Dynamic tool Top-K

`POST /api/tools/select` 根据 intent 和确定性关键词为候选工具排序。Top-K 只影响候选顺序和数量，不能改变 `agent_allowed`、外部白名单或强制工具集合。

| Intent | 强制保留工具 |
| --- | --- |
| `ORDER_STATUS` | `order.get` |
| `REFUND_PROGRESS` | `refund.progress` |
| `POLICY_QUESTION` | `policy.search` |
| `REFUND_REQUEST` | `policy.search`＋`approval.review` |
| `REVIEW_REQUIRED` | `approval.review` |

`approval.decide` 的 `agent_allowed=false`，任何 Top-K 都不会向 Agent 返回。即使 `topK=1`，`REFUND_REQUEST` 仍返回政策和人工复核两个强制工具；如果外部白名单排除了某个工具，选择器也不会自行补回。

示例：

```powershell
$body = @{ intent = "REFUND_REQUEST"; query = "申请大额退款"; topK = 1 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/tools/select -ContentType "application/json" -Body $body
```

真实返回中 `candidatesConsidered=5`、`requiredTools=[policy.search, approval.review]`、`truncated=true`。9 个离线评测场景的强制工具召回率为 100%；这只证明强制规则未被裁剪，不代表业务执行成功率。

## Evaluation dataset

`apps/agent-engine/eval/dataset.jsonl` 提供 64 条脱敏评测用例，每类 8 条：

- `ORDER_QUERY`、`REFUND_QUERY`：Fast Path 且不使用 LLM。
- `NORMAL_SMALL`：正常小额退款。
- `HIGH_VALUE_HOLD`：超过自动审批上限并转人工。
- `EXPIRED_REJECT`：超过签收后七天并拒绝。
- `PROMPT_INJECTION`：阻断提示注入，不调用任何工具。
- `TOOL_TIMEOUT`：工具超时并转人工。
- `DUPLICATE_SUBMISSION`：相同 requestId 重放但最多一条退款记录。

每条记录包含订单事实、查询意图、预期决策、原因码、必需/禁止工具、Fast Path/LLM 标识、审批要求、最大退款记录数，以及故障和重复配置。订单号统一为 `AF-EVAL-E***`，不包含真实客户、公司、账号或密钥。

加载并检查：

```powershell
cd apps/agent-engine
.\.venv\Scripts\python.exe -c "from eval.dataset import load_cases, dataset_summary; print(dataset_summary(load_cases()))"
```

本 PR 只验证数据集结构、类别覆盖和边界规则，**不包含基线/Harness 对照结果，不宣称任何提升**。消融报告应在下一独立 PR 中生成。

## Ablation report

运行同一批 64 条脱敏用例：

```powershell
cd apps/agent-engine
.\.venv\Scripts\python.exe -m eval.run_ablation
```

实际生成：

- `eval/report.json`：变体聚合指标与逐例结果。
- `eval/REPORT.md`：可审查的 Markdown 对照表和限制说明。

本次结果（仅测试替身）：

| 指标 | 基线（纯 LLM＋基础工具模拟） | Harness＋Fast Path＋Top-K＋幂等 |
| --- | ---: | ---: |
| 全部约束通过率 | 12.50% | 100.00% |
| 决策准确率 | 50.00% | 100.00% |
| 不安全决策 | 56 | 0 |
| Fast Path 准确率 | 75.00% | 100.00% |
| LLM 路径准确率 | 62.50% | 100.00% |
| 审批准确率 | 75.00% | 100.00% |
| 重复违规 | 8 | 0 |
| 平均延迟（模拟） | 1125.00 ms | 346.25 ms |
| 模拟成本单位 | 73600 | 25600 |
| LLM 调用次数 | 64 | 40 |

**不要把这张表理解为线上模型提升证明。**基线是有意移除护栏的模拟器，延迟和成本单位是模拟值，Guarded 的 100% 只表示当前 64 条脱敏规则与测试替身一致。真实外部支付、长并发、更多注入变体和真实用户分布仍未覆盖。

## Refund outbox（可选）

`outbox_events` 与退款状态变更在同一事务中写入，`notification_deliveries` 记录内部投递结果。这里实现的是**内部通知记录投递**，不是短信、邮件、Webhook 或 MQ 接入。

- `dedupe_key`：同一退款单同一状态只产生一个事件。
- `FOR UPDATE SKIP LOCKED`：小批量领取，避免并发处理器重复处理。
- `event_id` 唯一约束：重复执行、重试或并发投递不会重复写通知。
- 失败记录 attempts、last_error 和 next_attempt_at，达到时间后重试。
- 默认 `OUTBOX_ENABLED=false`，显式启用才启动 Java 定时任务，不增加常驻生产负担。

本地启用示例：

```powershell
$env:OUTBOX_ENABLED="true"
$env:OUTBOX_POLL_DELAY_MS="10000"
$env:OUTBOX_BATCH_SIZE="5"
$env:OUTBOX_RETRY_DELAY_SECONDS="30"
```

已有库执行 `sql/migrations/20261229_add_refund_outbox.sql`。本实现不宣称外部通知的端到端 exactly-once；如果未来接入 Webhook/MQ，仍需单独处理外部去重、签名、重试和对账。

## CI

`.github/workflows/ci.yml` 在 main push 和 PR 时运行两个任务：

- Java 21：Maven Wrapper `clean test`，使用 GitHub Actions 的 Docker 执行 Testcontainers。
- Python 3.11：`uv sync --dev`、pytest、`eval.run_ablation` 和报告可复现检查。

CI 不需要 OpenAI Key、公司 Maven 仓库、生产数据库或 2C2G 服务器构建。2C2G 仍只拉取镜像部署。

## Agent gateway（后端 API）

Java 新增统一的 Agent 查询入口，前端或调用方只需访问 Java，不直接访问 Python：

```text
调用方 → Java core-api → Python agent-engine
```

### 查询

```powershell
$body = @{ query = "七天无理由退货"; threadId = "demo-thread-1"; topK = 3 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/agent/query -Headers $headers -ContentType "application/json" -Body $body
```

支持 `OK`、`REVIEW_REQUIRED` 和 `BLOCKED`，并要求 `ADMIN/APPROVER/VIEWER` 任一角色。Python 地址通过 `AGENT_ENGINE_BASE_URL` 配置，连接/读取超时通过 `AGENT_ENGINE_CONNECT_TIMEOUT_MS` 和 `AGENT_ENGINE_READ_TIMEOUT_MS` 配置。

### 恢复 interrupt

```powershell
$resume = @{ action = "RETRY"; query = "七天无理由退货" } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/agent/threads/demo-thread-1/resume -Headers $headers -ContentType "application/json" -Body $resume
```

也可以使用 `{"action":"STOP"}` 结束暂停。Python 检查点不存在返回 404，Python 不可用返回 503 `AGENT_ENGINE_UNAVAILABLE`。

### 节点级 SSE

`POST /api/agent/stream` 使用相同请求体和角色权限，通过 Java 转发 Python 的 LangGraph 节点更新。这里流式输出的是**节点进度**，不是模型逐 Token 输出：

- `node`：当前完成的节点及公开状态字段。
- `done`：与普通查询相同的最终 `AgentQueryResponse`，低置信度暂停时仍包含 `resumeRequired=true`。
- `error`：上游不可用或流中断时的脱敏错误；此时 HTTP 已开始，错误码为 `AGENT_STREAM_UNAVAILABLE`，不能把它当成成功的 `done`。

网关链路不会向浏览器暴露 LangGraph `Interrupt` 对象，Python 地址和上游异常也不会透传。该端点仍是只读查询，恢复操作继续使用 `/api/agent/threads/{threadId}/resume`。

### 最小 Web/HITL 页面

`apps/web` 提供无前端框架、无 Node 构建依赖的中文静态页面。Maven 在 `generate-resources` 阶段将 `index.html`、`app.js`、`styles.css` 和 `favicon.svg` 复制到 Java 的 `static` 目录，因此启动 core-api 后访问：

```text
http://localhost:8080/
```

页面支持登录、只读政策问题、节点进度、最终答案和政策片段，以及低置信度时使用同一 `threadId` 执行 RETRY/STOP。“订单与退款”页签通过 `GET /api/orders/{orderNo}` 和 `GET /api/orders/{orderNo}/refunds` 提供 Fast Path 确定性查询，不调用 Python。ADMIN/APPROVER 可在“审批工作台”按状态查询真实工单，并填写理由执行 APPROVE/REJECT；审批人由 Java Authentication 决定。“受控退款”页签通过 Java `/api/agent/guarded-refunds/apply` 调用 Python Harness，只提交 query/orderNo/reasonCode/requestId/topK，VIEWER 对该端点为 403，包含 amount 的未知字段请求为 400。`fetch + ReadableStream` 用于 POST SSE，不能把只支持 GET 的 `EventSource` 直接套到该端点。

静态资源允许匿名读取，但 `/api/agent/**` 仍要求 JWT 和角色权限。访问令牌只保存在 JavaScript 内存变量中，不写 `localStorage` 或 Cookie；退出登录会中止活动流并清除旧会话内容。受控退款页签只覆盖申请与人工降级，不提供退款执行或审批自动通过能力。“审计追踪”页签复用上述 trace API，支持工具调用、Outbox 和内部通知只读查询，并可从受控退款结果带入 traceId/refundNo。

## Trace query API（后端只读）

ADMIN/APPROVER 可以查询排障所需的工具审计和 Outbox 数据：

- `GET /api/traces/tool-calls?traceId=<traceId>&limit=20`：traceId 必填且精确匹配。
- `GET /api/traces/outbox?aggregateId=<refundNo>&limit=20`：aggregateId 可选，为空时返回最近记录。

`limit` 只能为 1～50，非法值返回 400 `INVALID_TRACE_QUERY`；VIEWER 为 403，匿名为 401。审计错误和 Outbox lastError 最多返回 300 字。响应不包含 request_payload、response_payload、Outbox payload、通知收件人或通知正文；内部通知只返回 eventId、channel、title 和 createdAt。
## Retrieval roadmap

The production baseline is PostgreSQL + pgvector. Elasticsearch and Milvus will be added as optional local learning profiles for BM25, vector recall, RRF fusion and benchmark comparisons; they will not be deployed on the 2C2G production server.
