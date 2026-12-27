# Session Handoff

- **更新时间**: 2026-12-26 11:23
- **当前目标**: 在 Python `agent-engine` 建立确定性只读 Fast Path，订单状态与退款进度直连 Java，避免简单诉求进入 LLM/ReAct。
- **来源锚点**: 当前分支 `feat/agent-engine-fast-path`；基点/远程 main `cb39ee7d4a0fcab99c8168d3bd40af60e70bb6c8`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含人工审批 PR #11 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `apps/agent-engine/pyproject.toml`、`uv.lock`、`agent_engine/config.py`、`main.py`、`fastpath/` 和 pytest 测试。
  - 依赖仅 FastAPI、httpx、Pydantic Settings、Uvicorn 及测试库；没有 LangGraph、OpenAI SDK、ReAct 或新中间件。
  - 更新 `.env.example`、README 和本交接文件；未修改 Java 代码、数据库或生产部署方式。
  - 所有 Python 函数和方法均已补充中文 docstring，并在 AGENTS/ENGINEERING 中固化为后续规范。
- **接口与安全边界**:
  - `GET /health` 返回 `{"status":"UP","service":"agent-engine"}`。
  - `POST /api/fast-path/query` 接受 `intent=ORDER_STATUS|REFUND_PROGRESS` 和 `orderNo`，按枚举直接选择 Java 只读 API。
  - FastPathService 依赖 CoreApiGateway Protocol；测试 FakeGateway 证明每次只调用对应只读方法，非法 intent 返回 422 且零工具调用。
  - CoreApiClient 使用共享 AsyncClient 和短期 JWT 缓存，提前 30 秒刷新；401 时使缓存失效并重新登录一次，不执行任何业务写请求。
  - Java 已脱敏错误保持状态码和 payload；连接/配置失败统一返回 503 `CORE_API_UNAVAILABLE`。
  - 本地 `.env` 已配置 CORE_API_USERNAME/PASSWORD，未打印或提交；FastAPI 只绑定 127.0.0.1，不作为公网网关。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：9 passed、0 failed、0 skipped。
  - 测试覆盖健康检查、两种 intent、Java 404、连接失败脱敏、非法 intent、无 LLM/ReAct/写依赖、JWT 缓存和 401 刷新。
  - 有 1 条 StarletteDeprecationWarning（TestClient 建议未来迁移 httpx2），不影响测试结果，未隐藏。
  - `uv lock --check` 成功，锁文件可复现。
  - 实际启动 Java＋FastAPI：health 200；ORDER_STATUS 与 Java 原始订单字段一致；REFUND_PROGRESS 与 Java 原始退款列表一致；未知订单 404。
  - Java 和 FastAPI 手动进程均已停止，8080/8000 无监听；PostgreSQL/Redis 继续运行。
- **明确未做**:
  - 无 LangGraph Agent Path、RAG、自然语言路由、Harness、SSE、退款写工具或前端页面。

## 2. 关键决策与原因（Decisions & Why）

- **显式 intent 路由**: 当前只接受确定性枚举，避免为了“智能”而在简单查询前增加 LLM 分类成本和不确定性。
- **Protocol 隔离 Java 客户端**: FastPathService 不直接依赖 httpx，测试可精确证明只读调用，后续 Harness 也可复用边界。
- **短期 JWT 缓存**: 避免每次 Fast Path 查询都重新登录，同时不引入持久 Token 或新认证中间件。
- **只读刷新策略**: 401 仅重新登录并重放 GET，不涉及退款写操作，不与后续 Harness 通用重试框架混写。
- **uv lock**: 固定 Python 3.11 环境依赖，保证本地与后续 CI 可复现。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 把简单订单/退款查询放进 ReAct —— 增加延迟和 Token 消耗，当前直接调用 Java。
- ❌ 用文本搜索 ReAct 单词证明无依赖 —— 会误伤中文注释；已改为 AST 解析 imports 和检查 Service 写调用。
- ❌ 401 后保留原缓存继续重试 —— 会重复 401；当前先失效缓存再登录一次。
- ❌ 将 FastAPI 暴露为公网网关 —— 当前只绑定 loopback，后续仍由 Java 对外承接前端。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/agent_engine/fastpath/service.py`（确定性 intent 分发）
  - `apps/agent-engine/agent_engine/fastpath/core_api.py`（Java 只读客户端和 JWT 缓存）
  - `apps/agent-engine/agent_engine/main.py`（FastAPI、依赖注入和异常映射）
  - `apps/agent-engine/tests/test_fastpath.py`
  - `apps/agent-engine/tests/test_core_api_client.py`
  - `apps/agent-engine/pyproject.toml` 与 `uv.lock`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Token、缓存或构建产物。
  2. 用户提交，建议 `feat(agent-engine): 新增只读 Fast Path 查询`，再推送并创建 PR。
  3. PR 记录 9 passed、TestClient 警告和 Java/FastAPI 实际响应一致证据；用户自审并合并。
  4. 合并后进入 `feat/agent-engine-policy-retrieval`：先实测 OpenAI 兼容中转站 embedding 维度，再调整 vector 表结构和中文检索兜底，禁止先猜维度。
