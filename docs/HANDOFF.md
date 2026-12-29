# Session Handoff

- **更新时间**: 2026-12-29 23:05
- **当前目标**: 用 Java 网关统一承接 Agent 查询与 interrupt 恢复，形成“调用方→Java→Python”的后端入口，不增加前端页面或 SSE。
- **来源锚点**: 当前分支 `feat/core-api-agent-gateway`；基点/远程 main `bfb340e6593935bb3437185455d20f33e0718ce3`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 CI PR #21 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `agent/config`、`agent/controller`、`agent/dto/request`、`agent/dto/response`、`agent/service`、`agent/service/impl`、`agent/exception` 和 `AgentGatewayIntegrationTest`。
  - `SecurityConfig` 为 `/api/agent/**` 增加 ADMIN/APPROVER/VIEWER 只读访问规则。
  - `application.yml` 增加 agent.engine.base-url、connect/read timeout；GlobalExceptionHandler 增加 AgentGatewayException 映射。
  - 更新 README 和本交接文件；未修改 Python 业务逻辑或数据库结构。
- **接口与边界**:
  - `POST /api/agent/query`：Java 将 query/threadId/topK 转发到 Python 同名接口。
  - `POST /api/agent/threads/{threadId}/resume`：Java 转发 RETRY/STOP；RETRY 缺 query 时 Java 返回 400 INVALID_RESUME_QUERY。
  - 正常返回 AgentQueryResponse：status、threadId、answer、source、confidence、reasonCode、chunks、resumeRequired。
  - Python 检查点不存在返回 404；Python 网络不可用返回 503 AGENT_ENGINE_UNAVAILABLE；Python 错误 code 仅提取可公开部分，非 JSON 内部错误不外泄。
  - `RestClient.Builder` 使用 baseUrl 和 SimpleClientHttpRequestFactory 超时配置，不使用 WebFlux，不新增中间件。
  - 本 PR 只有后端 API，没有浏览器页面、SSE 或退款写工具。
- **已验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：69 passed、0 failed、0 skipped。
  - 新增网关测试 8 个：正常查询、低置信度与恢复、注入、检查点不存在、Python 不可用、服务端错误、非法恢复、匿名 401。
  - 真实 Java＋Python 联调：七天政策查询返回 OK/VECTOR 和只读政策解释；refund 返回 REVIEW_REQUIRED/resumeRequired=true；RETRY 后 OK/resumeRequired=false；注入返回 BLOCKED。
  - Java 和 FastAPI 已停止，8080/8000 无监听；PostgreSQL/Redis 保持运行。
- **明确未做**:
  - 无前端页面、SSE 流式响应、WebSocket、部署或外部通知渠道。

## 2. 关键决策与原因（Decisions & Why）

- **统一 Java 入口**: 调用方只接触 Java，保留现有 JWT/RBAC、错误格式和业务边界，前端无需知道 Python 地址。
- **Builder 注入与 Mock**: 使用 RestClient.Builder 便于 MockRestServiceServer 验证调用，不引入 WebFlux 或额外客户端框架。
- **小垂直切片**: 查询与 resume 是同一个只读用户流程，不把 SSE/前端/部署混入本 PR。
- **错误脱敏**: Python 业务 code 可透传，连接细节和非 JSON 内部错误不返回调用方。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 将 RestClient 实例交给 MockRestServiceServer.bindTo —— 应绑定 RestClient.Builder，已按 Spring 用法修正。
- ❌ 用 withSuccess 模拟 Python 错误 —— 默认 HTTP 200，已改 withStatus 并验证错误映射。
- ❌ 让前端直接访问 Python —— 当前统一从 Java 进入，保持权限和受控工具边界。
- ❌ 在网关 PR 混入 SSE 或页面 —— 本 PR 仅后端查询与恢复。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/agent/controller/AgentGatewayController.java`
  - `apps/core-api/src/main/java/com/actionflow/core/agent/service/impl/AgentGatewayServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/agent/config/AgentGatewayConfig.java`
  - `apps/core-api/src/test/java/com/actionflow/core/agent/controller/AgentGatewayIntegrationTest.java`
  - `apps/core-api/src/main/resources/application.yml`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、Token、构建产物或真实凭据。
  2. 用户提交，建议 `feat(core-api): 新增统一 Agent 查询网关`，再推送并创建 PR。
  3. PR 记录 69 passed 和真实 Java→Python 正常/恢复/注入证据；用户自审并合并。
  4. 下一步进入 `feat/web-sse-hitl`：先实现 SSE 只读输出，再实现最小 Web/HITL 页面，仍保持小 PR。
