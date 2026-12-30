# Session Handoff

- **更新时间**: 2026-12-30 21:49
- **当前目标**: 为最终审计追踪页面提供真实、有界、脱敏的 Java 只读查询；当前后端 PR 待提交，随后独立接 Web。
- **来源锚点**: 当前分支 `feat/core-api-trace-query`；基点 `046944a`（受控退款 PR #28）；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）
- **已合并**: PR #26 Fast Path、#27 审批、#28 受控退款；最新基点 `046944a`。
- **新增 trace 模块**: controller、dto/response、mapper、service、impl、exception 分层；不把排障查询塞入 Outbox 投递 Service。
- **接口**: `GET /api/traces/tool-calls` 必须精确 traceId；`GET /api/traces/outbox` 可按 aggregateId 过滤或查最近记录；limit 默认 20，只能 1～50。
- **权限**: `/api/traces/**` 仅 ADMIN/APPROVER；VIEWER 403，匿名 401。非法查询返回 400 `INVALID_TRACE_QUERY`。
- **脱敏**: 不读取/返回 request_payload、response_payload、Outbox payload、通知 recipient/content；error_message/last_error 在 SQL 中 left(...,300)；通知只返回 eventId/channel/title/createdAt。
- **测试**: 新增 trace-schema.sql 和 TraceQueryIntegrationTest 3 项，覆盖精确过滤、limit、权限、错误截断和敏感字段不泄露；定向通过。
- **全量验证**: `clean package` 为 80 passed、0 failed、0 skipped，Jar 构建成功；README 已补接口文档。
- **未做**: 尚未新增 Web 追踪页，不改变 audit/outbox 表结构，不提供投递重试或写操作。

## 2. 关键决策与原因（Decisions & Why）
- **独立读模型**: trace 只读查询与 Outbox 写/投递职责分离，避免跨业务模块堆 SQL。
- **有界查询**: 非法 limit 明确 400，不静默夹取；通知 CTE 只查同一批事件，防止带出其他记录。
- **最小披露**: 页面排障不需要 payload、收件人或正文，因此 DTO 根本没有这些字段。
- **小 PR**: 本 PR 只提供后端 API，Web 追踪页另开分支。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）
- ❌ 原样返回 JSONB payload/通知正文 —— 可能包含业务或个人信息，本 PR 明确排除。
- ❌ 无 traceId 查询全部 audit_tool_calls —— 必须精确 traceId 并限制条数。
- ❌ 将测试 created_at 作为字符串传 TIMESTAMPTZ —— PostgreSQL 拒绝，已改 OffsetDateTime 后通过。

## 4. 精确锚点与下一步（Next Immediate Steps）
- **核心文件**: `apps/core-api/src/main/java/com/actionflow/core/trace/`；`TraceQueryIntegrationTest`；`trace-schema.sql`；SecurityConfig；GlobalExceptionHandler。
- **下一步**:
  1. 提交 `feat(core-api): 新增工具审计与 Outbox 只读查询`，推送建 PR，CI 通过后按用户授权合并。
  2. 从最新 main 建 `feat/web-trace`：接入 traceId 审计查询、退款单号 Outbox 查询和内部通知列表，所有文本继续 textContent。
  3. 页面验收后评估部署与最终操作手册，不把部署混入追踪 PR。