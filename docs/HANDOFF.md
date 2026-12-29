# Session Handoff

- **更新时间**: 2026-12-29 23:50
- **当前目标**: 合并只读节点级 SSE，再在独立分支实现最小 Web/HITL 页面；保持“浏览器→Java→Python”，不直接访问 Python，不开放自动审批或退款写工具。
- **来源锚点**: 当前分支 `feat/web-sse-hitl`；基点 `af67241651c8e87a8f0082c6ec0aef4d141b5328`（PR #22 已合并）；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前 SSE 修改尚未提交、尚未推送；不包含前端页面。
  - 修改 `README.md`、本文件、Python `graph/service.py`、`main.py` 及两组 Python 测试。
  - 新增 Java `AgentStreamController`、`AgentStreamService`、`AgentStreamServiceImpl` 和 `AgentStreamIntegrationTest`。
  - `AgentGatewayConfig` 最终无 Diff，SSE 复用已有 `RestClient.Builder`、连接/读取超时配置，没有新增 HTTP 客户端或中间件。
- **接口与边界**:
  - `POST /api/agent/stream`：Java 鉴权后调用 Python 同名接口，使用 `SseEmitter` 返回 `node`、`done` 或脱敏 `error` 事件。
  - 流式内容是 LangGraph **节点进度**，不是模型 Token 流；`done.data` 与普通查询响应一致。
  - 低置信度/注入仍由已有只读图处理，恢复继续使用 `POST /api/agent/threads/{threadId}/resume`。
  - Java 用虚拟线程逐行读取上游原始流，不把完整 SSE 聚合成大 JSON；HTTP 开始后的上游失败以 `AGENT_STREAM_UNAVAILABLE` 错误事件结束。
  - Python 跳过内部 `__interrupt__` 更新；暂停原因和 `resumeRequired` 由最终 `done` 表达，不向浏览器序列化 LangGraph `Interrupt` 对象。
  - 检索片段改为按 Pydantic alias 输出，SSE 中保留 `policyCode`、`policyVersion` 等既有 API 字段名。
- **已验证结果**:
  - Java `.\mvnw.cmd --no-transfer-progress clean test`：72 passed、0 failed、0 skipped。
  - Python `uv run python -m pytest -q`：81 passed；仅有 LangChain pending deprecation warning。
  - `uv run python -m eval.run_ablation` 成功，64 条数据报告可重复生成，`eval/report.json` 与 `eval/REPORT.md` 无 Diff。
  - Java 定向 SSE 测试 3 个：正常 node/done、匿名 401、Python 503 转为公开 error 且不泄露上游 code。
  - Python 新增正常流、注入流、低置信度 JSON 安全和 FastAPI SSE/header 测试。
  - 真实 Java＋Python＋PostgreSQL 联调：政策问题返回 `OK/VECTOR` 和 `policyCode`；`refund` 返回 `REVIEW_REQUIRED/resumeRequired=true`，无 `__interrupt__` 事件。
  - 联调后 Java/Python 已停止；本地 PostgreSQL/Redis 保持运行。未提交或打印 `.env` 中的凭据。
- **未解决报错/阻塞**: 无当前功能阻塞；全量 Java 测试期间仍有既有 Outbox 测试上下文的定时任务 SQL 日志，但 72 项测试全部通过，本 PR 未改 Outbox。

## 2. 关键决策与原因（Decisions & Why）

- **PR 拆分**: 本 PR 只做后端只读 SSE；最小 Web/HITL 页面在合并后从最新 main 建独立分支，避免前后端多阶段混入一个 PR。
- **复用 RestClient**: 使用 `exchange` 原始响应体，而不是 JDK HttpClient 或 WebFlux —— 复用现有配置，避免新依赖和第二套超时配置。
- **失败关闭**: SSE 已开始后无法改 HTTP 状态，所以发送公开 `error` 事件；前端不得把 `error` 当成成功 `done`。
- **资源约束**: 不增加中间件、数据库表、生产常驻进程或前端构建服务；Java/Python 仍在宿主机运行。
- **注释与规范**: Java 类、业务接口、Controller 端点保留中文职责注释；Python 新函数/异步生成器有中文 docstring，复杂边界解释设计原因。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 直接 `json.dumps` LangGraph `__interrupt__` 更新 —— 真实联调报 `TypeError: Object of type Interrupt is not JSON serializable`；应跳过内部更新，由 `done` 返回公开暂停状态。
- ❌ `RestClient.retrieve().body(InputStream.class)` 读取 `text/event-stream` —— 报 `UnknownContentTypeException`；改用 `exchange` 的 `response.getBody()` 逐行读取。
- ❌ 在 SSE 已开始后尝试把上游异常改成 HTTP 503 —— 响应状态已提交；必须发送脱敏 `error` 事件。
- ❌ 从仓库根目录执行项目级 `uv run` —— 可能读取全局 Python 元数据并报无效 llvmlite egg-info；统一在 `apps/agent-engine` 工作目录执行。
- ❌ 把 SSE 与前端页面一起提交 —— 不符合小垂直切片；本 PR 仅后端流式能力。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/agent/service/impl/AgentStreamServiceImpl.java`（虚拟线程、原始流、公开 error）
  - `apps/core-api/src/main/java/com/actionflow/core/agent/controller/AgentStreamController.java`（Java 统一入口）
  - `apps/core-api/src/test/java/com/actionflow/core/agent/controller/AgentStreamIntegrationTest.java`（正常、匿名和上游失败）
  - `apps/agent-engine/agent_engine/graph/service.py`（`AgentService.stream`，跳过内部 interrupt）
  - `apps/agent-engine/agent_engine/main.py`（FastAPI SSE 格式化与 no-cache）
  - `apps/agent-engine/tests/test_agent_graph.py`（正常、注入、低置信度流）
  - `README.md`（node/done/error 契约与非 Token 流说明）
- **下一步动作（按顺序）**:
  1. 检查最终 `git status`、完整 Diff 和暂存内容，提交 `feat(agent): 新增只读节点级 SSE`，推送并创建 PR。
  2. 等 Java/Python CI 通过，自审后 Squash Merge，同步本地 main。
  3. 从最新 main 创建独立 `feat/web-hitl-chat`：实现最小登录、查询、node/done 展示及 RETRY/STOP 页面；JWT 仅保存在页面内存，不直接调用 Python，不做审批写操作。
  4. Web PR 单独做正常、人工恢复、注入/错误和匿名场景验收，再提交；不得复用本 SSE PR 的提交记录冒充前端测试证据。