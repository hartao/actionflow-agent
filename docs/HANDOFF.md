# Session Handoff

- **更新时间**: 2026-12-28 09:10
- **当前目标**: 使用 LangGraph 建立只读 Agent Path，具备提示注入阻断、政策检索、只读答案、interrupt 人工暂停和 PostgreSQL 检查点恢复，不开放任何退款写工具。
- **来源锚点**: 当前分支 `feat/agent-engine-langgraph-readonly`；基点/远程 main `a5154705087c9da9650783f56c4b70c0c0cf29fc`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含政策检索 PR #13 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `graph/state.py`、`schemas.py`、`errors.py`、`answer.py`、`service.py`、`run.py` 和 Agent/API 测试。
  - 新增依赖 LangGraph 0.6.11、langgraph-checkpoint-postgres 2.0.25、psycopg[binary] 3.3.11 等；`uv.lock` 已更新。
  - `main.py` 新增 `/api/agent/query`、`/api/agent/threads/{thread_id}/resume`，以及 Checkpointer 生命周期和初始化锁。
  - 更新 README 和本交接文件；未修改 Java 业务代码、业务表或生产中间件。
- **只读图与人工恢复**:
  - 图节点只有 `guard/retrieve/answer/review`，没有退款申请、审批或执行节点。
  - guard 对确定性提示注入和直接写操作意图返回 BLOCKED；注入测试证明检索和答案客户端均未调用。
  - retrieve 复用现有 PolicyRetrievalService；answer 仅使用检索片段生成解释，系统提示禁止编造金额、资格或执行退款。
  - 答案服务 HTTP/解析失败返回 REVIEW_REQUIRED，不自动完成。
  - review 使用 `interrupt()` 暂停；RETRY 使用 `Command(resume)` 重新检索，STOP 结束暂停。
  - 状态仅保存可序列化字典，threadId 相同即可恢复；测试使用第二个图实例验证恢复。
  - 注入检查只是确定性基线，不等同完整 Prompt 注入防护，后续 Harness 仍需步数、超时、白名单和审计。
- **PostgreSQL Checkpointer**:
  - `AsyncPostgresSaver.setup()` 自动创建 `checkpoints`、`checkpoint_blobs`、`checkpoint_writes`、`checkpoint_migrations` 四张表。
  - 实测 `thread-live-resume` 写入 7 个检查点，`thread-live-injection` 写入 4 个检查点；测试后已按前缀清理，未保留测试线程。
  - Windows 下 Uvicorn 默认强制 Proactor，psycopg 异步连接不支持；`agent_engine.run` 通过 `loop="asyncio:SelectorEventLoop"` 解决，README 已统一启动命令。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：31 passed、0 failed、0 skipped。
  - 测试覆盖正常只读答案、注入阻断、跨实例恢复、STOP、无写节点、答案失败转人工、Resume 参数校验、答案客户端和 3 个 API 场景。
  - 最新运行有 1 条 LangChainPendingDeprecationWarning（checkpoint serializer 默认 allowed_objects 后续将变化），未隐藏。
  - 真实 API：`refund` 返回 REVIEW_REQUIRED/resumeRequired=true；同 threadId RETRY 后返回 OK/VECTOR，模型生成只读政策解释并明确不批准退款。
  - 注入请求返回 BLOCKED/resumeRequired=true，STOP 后 resumeRequired=false。
  - FastAPI 已停止，8000 无监听；PostgreSQL/Redis 继续运行。
- **明确未做**:
  - 无 ReAct 写循环、Harness、SSE、动态工具 Top-K、通用工具重试或自动退款。

## 2. 关键决策与原因（Decisions & Why）

- **显式四节点图**: 先建立可解释、可测试的只读路径，不提前开放复杂 ReAct 或写工具。
- **interrupt 驱动人工暂停**: 低置信度和注入保持可恢复状态，而不是简单丢失上下文或静默放行。
- **复用检索服务**: 向量、关键词和降级逻辑不重复实现，Agent 只增加状态流转与答案生成。
- **检查点仅存图状态**: PostgreSQL 继续复用，未引入新中间件；Java 业务表和退款工具不暴露给图。
- **统一 Windows 启动入口**: 只设置 policy 不足以覆盖 Uvicorn 默认 Proactor，必须显式指定 Selector loop factory。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 把 Pydantic 对象直接放入检查点状态 —— 已改为可序列化 dict，回答时再恢复 RetrievedChunk。
- ❌ 用进程内变量证明恢复 —— 已用相同 saver 的第二个图实例验证。
- ❌ 答案服务失败直接结束 —— 已转为 REVIEW_REQUIRED 并进入 interrupt。
- ❌ Windows 只调用 set_event_loop_policy —— Uvicorn 仍选 Proactor，必须通过 `asyncio:SelectorEventLoop` 显式启动。
- ❌ 在图中注册退款写工具验证 Agent —— 当前节点清单和注入测试均禁止。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/agent_engine/graph/service.py`（四节点图、interrupt/resume）
  - `apps/agent-engine/agent_engine/graph/answer.py`（只读政策答案客户端）
  - `apps/agent-engine/agent_engine/graph/state.py`（可序列化图状态）
  - `apps/agent-engine/agent_engine/main.py`（Agent API 与 Checkpointer 生命周期）
  - `apps/agent-engine/agent_engine/run.py`（Windows Selector 启动入口）
  - `apps/agent-engine/tests/test_agent_graph.py`、`test_agent_api.py`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token、测试检查点或缓存。
  2. 用户提交，建议 `feat(agent-engine): 新增只读 LangGraph Agent Path`，再推送并创建 PR。
  3. PR 记录 31 passed、真实 PostgreSQL 检查点、跨实例恢复和注入/RETRY/STOP 证据，同时注明 LangChain 警告；用户自审并合并。
  4. 合并后进入 `feat/agent-engine-harness-core`：max_steps、单次/总超时、工具白名单、Pydantic、有限重试和 audit_tool_calls，仍不开放真实写工具。
