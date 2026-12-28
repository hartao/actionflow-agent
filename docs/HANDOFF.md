# Session Handoff

- **更新时间**: 2026-12-28 22:25
- **当前目标**: 将政策检索、Harness、Java 退款申请与通用人工复核串成受控写流程，支持低置信度/失败降级、幂等、超时禁重试和每次请求状态隔离。
- **来源锚点**: 当前分支 `feat/agent-engine-guarded-refund`；基点/远程 main `1486ccbc78ca756ab47aaff556aab6e8c5e6e3dc`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 Harness PR #15 的最新 main 创建；所有修改尚未提交、尚未推送。
  - Java 新增 `ApprovalReviewRequest`、`ApprovalReviewService`、`ApprovalReviewServiceImpl`、`UnsupportedReviewReasonException`，并扩展 ApprovalTicketController/Mapper/决策状态机。
  - `approval_tickets.refund_id` 改为可空，新增 `20261228_allow_generic_approval_reviews.sql`；已有退款审批保持原锁定与状态更新。
  - Python `CoreApiClient` 新增 apply_refund/create_review 和统一受控 JSON 发送；新增 `agent_engine/refund/schemas.py`、`service.py`、`main.py` guarded endpoint。
  - 新增通用复核 Java 测试 3 个、Python guarded refund 测试 10 个及每请求 Harness 状态隔离回归。
- **受控执行与降级边界**:
  - `POST /api/guarded-refunds/apply` 先走政策检索，低置信度不调用退款，直接创建通用人工复核。
  - `refund.apply` 使用 ID-Only，input_model 和 Harness 拒绝额外金额/资格字段，idempotent=False，任何超时或业务失败均不自动重试。
  - `approval.review` 使用 traceId+toolCallId 生成确定性 ticket_no，`ON CONFLICT DO NOTHING` 保证重复/并发复核唯一，允许有限幂等重试。
  - Java 返回 ELIGIBLE/REVIEW_REQUIRED/REJECTED 时分别映射 SUCCEEDED/REVIEW_REQUIRED/REJECTED；已有 Java 审批不重复创建通用工单。
  - 工具失败后复核可用时创建通用工单；Java 与复核同时不可用时明确返回 FAILED/REVIEW_CREATION_FAILED，不静默成功。
  - 每次 apply 新建 AgentHarness，避免跨请求共享 deadline、max_steps、连续失败和 trace_id；共享仅限客户端、检索与审计连接池。
  - 通用复核 `refund_id=NULL`，决策时只更新工单；LEFT JOIN 保证无退款单也能列表/查看，已有退款审批仍更新 refund_records。
- **已验证结果**:
  - Java：`.\mvnw.cmd --no-transfer-progress clean test`，56 passed、0 failed、0 skipped。
  - Python：`.\.venv\Scripts\python.exe -m pytest -q`，51 passed、0 failed、0 skipped。
  - Java 通用复核测试覆盖无退款单、重复/并发唯一性和批准；Python 覆盖低置信度、成功、Java 复核/拒绝、工具失败不重试、复核失败、金额拒绝、API、网络 POST 不重放和独立状态。
  - 本地迁移后 approval_tickets.refund_id 为 YES nullable；完整 init.sql 在临时空库验证同为 YES，临时库已删除。
  - 真实链路：`refund` 返回 REVIEW_REQUIRED 并创建 NULL refund_id 通用工单；正常查询返回 SUCCEEDED/ELIGIBLE 和 RF 编号；未知订单返回 REVIEW_REQUIRED/TOOL_FAILED 并创建通用工单。
  - Java 与复核同时不可用时返回 FAILED/REVIEW_CREATION_FAILED；修正共享 Harness 后第二次申请不再继承 TOTAL_TIMEOUT。
  - 真实检查到 2 张 PENDING 通用工单、9 条工具审计，已全部清理；1 条演示退款与 2 条幂等日志已清理，演示 delivered_at 恢复为 now-5d。
  - FastAPI/Java 已停止，8000/8080 无监听；PostgreSQL/Redis 保持运行。最新 Python 有 1 条 LangChainPendingDeprecationWarning。
- **明确未做**:
  - 未实现真实资金执行、动态工具 Top-K、SSE、前端或自动放款；SUCCEEDED/ELIGIBLE 只表示受控申请被 Java 接受。

## 2. 关键决策与原因（Decisions & Why）

- **通用复核而非伪造退款**: 工具越权/超时可能发生在退款创建前，nullable refund_id 才能保留真实审计和人工入口。
- **确定性 ticket_no**: 同一 trace/toolCall 的重复或并发复核在数据库唯一约束下去重，无需额外去重表或中间件。
- **写操作默认不重试**: 即使 Java 有 requestId 幂等，Harness 也不自动重放写操作，尤其避免超时未知结果导致重复副作用。
- **每请求独立 Harness**: 审计可共享，运行状态不可共享，防止第二次申请继承首次超时或失败状态。
- **Java 继续裁决**: Python 只负责检索、执行护栏和降级，金额、资格、幂等与退款状态仍由 Java/PostgreSQL 决定。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 在 refund_id NOT NULL 时创建通用失败工单 —— 会迫使伪造退款；已通过迁移支持真实通用复核。
- ❌ 在 app.state 单例中保存 Harness 运行状态 —— 会跨请求继承总超时，已改为每 apply 新建实例并加回归。
- ❌ 把超时写请求当成普通幂等 GET 重放 —— refund.apply 禁止自动重试。
- ❌ 通用工单仍用 INNER JOIN 退款/订单 —— 已改 LEFT JOIN，NULL refund 也可查询。
- ❌ 复核失败仍返回 REVIEW_REQUIRED 假装已建单 —— 当前明确 REVIEW_CREATION_FAILED。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/agent_engine/refund/service.py`（检索、受控申请、人工降级和状态隔离）
  - `apps/agent-engine/agent_engine/refund/schemas.py`
  - `apps/agent-engine/agent_engine/fastpath/core_api.py`（受控写/复核客户端）
  - `apps/core-api/src/main/java/com/actionflow/core/approval/service/impl/ApprovalReviewServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/approval/service/impl/ApprovalTicketServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/approval/mapper/ApprovalTicketMapper.java`
  - `sql/migrations/20261228_allow_generic_approval_reviews.sql`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token、测试工单、测试审计或缓存。
  2. 用户提交，建议 `feat(agent-engine): 新增 Harness 防护退款流程`，再推送并创建 PR。
  3. PR 记录 Java 56、Python 51、真实通用复核/正常申请/失败降级、每请求状态隔离和清理证据；用户自审并合并。
  4. 合并后进入 `feat/agent-engine-tool-topk`：动态工具 Top-K 独立优化，验证召回率且不得扩大白名单或删除权限/政策/审批步骤。
