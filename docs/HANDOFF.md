# Session Handoff

- **更新时间**: 2026-12-26 10:45
- **当前目标**: 实现 ID-Only 退款申请，以 PostgreSQL 事务、幂等重放和并发锁防止重复/超额退款，同时保持 Java 确定性裁决。
- **来源锚点**: 当前分支 `feat/core-api-refund-request`；基点/远程 main `a6dd408af21f346cdd9d6c341ec802eeeff26b05`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含退款政策 PR #9 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `RefundApplicationController`、`RefundApplicationService`、`RefundApplicationServiceImpl`、ID-Only 请求/响应 DTO、`RefundIdempotencyLog` 实体与 Mapper、三个业务异常。
  - `OrderMapper` 新增 `findByOrderNoForUpdate`；`RefundPolicyService` 新增事务内 `evaluateForUpdate`，复用同一套确定性规则。
  - `SecurityConfig` 限制 `POST /api/refunds` 为 ADMIN/APPROVER；Jackson 开启未知字段失败；全局 Advice 增加请求、幂等冲突与不支持原因响应。
  - 新增 `RefundApplicationIntegrationTest` 10 个测试，更新 README 和本交接文件；未修改生产表结构或新增中间件。
- **接口与事务语义**:
  - `POST /api/refunds` 只接受 `orderNo`、`reasonCode`、`requestId`；额外 `amount/eligible` 等字段返回 400 `INVALID_REQUEST`。
  - 当前只支持 `SEVEN_DAY_NO_REASON`，其他原因返回 400 `UNSUPPORTED_REASON_CODE`；VIEWER 提交返回 403。
  - `ELIGIBLE` 创建 `APPROVED` 但不执行；`REVIEW_REQUIRED` 创建 `PENDING_APPROVAL`；`REJECTED` 不伪造退款记录，只保存幂等拒绝结果。
  - 相同 requestId 使用 `hashtextextended` 的 PostgreSQL 事务咨询锁串行化；相同内容从 JSONB 快照重放相同响应，不同内容返回 409 `IDEMPOTENCY_CONFLICT`。
  - 不同 requestId 申请同一订单时锁定订单行，再汇总最新占用金额，防止并发超额。
  - 幂等日志、退款记录和响应快照在同一 `@Transactional` 中提交；任何数据库失败整体回滚。
- **已验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：BUILD SUCCESS；Tests run 45、Failures 0、Errors 0、Skipped 0。
  - 新增申请测试 10 个：创建与重放、大额待审批、拒绝结果、requestId 冲突、额外金额字段、VIEWER、原因编码、同 requestId 并发、同订单并发、数据库失败回滚。
  - 并发验证：同 requestId 只有一条退款；不同 requestId 同订单仅一笔 ELIGIBLE，另一笔因额度耗尽 REJECTED，总退款金额不超过 199。
  - 回滚验证：触发器模拟退款插入失败后，refund_records 和 refund_idempotency_log 均为 0。
  - 本地手动申请返回 ELIGIBLE/APPROVED/199；重放响应完全一致，退款记录和响应快照计数为 1|1；伪造 amount 返回 400。
  - 手动演示退款与幂等日志已清理，Java 服务已停止；既有 35 个测试全部通过。
- **明确未做**:
  - 未实现人工审批工单、退款执行、外部支付调用、Agent 或自动放款；APPROVED 不代表资金已退。

## 2. 关键决策与原因（Decisions & Why）

- **ID-Only 输入**: 金额、资格和上限只能由 Java 查询 PostgreSQL 后重新计算，模型输入无法覆盖业务裁决。
- **requestId 咨询锁＋响应快照**: 避免相同请求在唯一约束前并发穿透，并保证重放结果一致。
- **订单行锁**: 防止不同请求同时读取相同剩余额度后双双写入，补足唯一 requestId 无法解决的同订单并发。
- **拒绝不写退款记录**: amount 必须大于零，不能为了记录拒绝而伪造金额；拒绝结果保存在幂等快照中。
- **事务内完成全部写入**: 防止出现“有退款无幂等快照”或“有幂等日志无业务结果”的部分提交。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ MyBatis 直接映射 PostgreSQL 咨询锁的 void 返回值 —— 会报 `No constructor found in void`；已改为外层 SELECT 1。
- ❌ 只依赖 request_id 唯一约束处理并发 —— 会产生唯一冲突而非可重放响应；已先加事务咨询锁。
- ❌ 只锁 requestId、不锁订单 —— 不同 requestId 仍可能超额；已增加订单行 FOR UPDATE。
- ❌ 接受客户端 amount/eligible 或信任第一次评估结果 —— 严格拒绝未知字段，并在锁内重新评估。
- ❌ 数据库失败后保留幂等日志 —— 必须整体回滚，已有触发器回滚测试证明。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/refund/service/impl/RefundApplicationServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/refund/mapper/RefundIdempotencyLogMapper.java`
  - `apps/core-api/src/main/java/com/actionflow/core/order/mapper/OrderMapper.java`
  - `apps/core-api/src/main/java/com/actionflow/core/refund/service/impl/RefundPolicyServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/config/SecurityConfig.java`
  - `apps/core-api/src/test/java/com/actionflow/core/refund/controller/RefundApplicationIntegrationTest.java`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、Token、临时退款数据或 `target/`。
  2. 用户提交，建议 `feat(core-api): 新增幂等退款申请接口`，再推送并创建 PR。
  3. PR 记录 45 个测试、同请求/同订单并发、回滚和本地重放证据；用户自审并合并。
  4. 合并后从最新 main 创建 `feat/core-api-approval-workflow`，实现 PENDING_APPROVAL 的人工审批状态机，不得把执行或 Agent 混入同一 PR。
