# Session Handoff

- **更新时间**: 2026-12-25 17:49
- **当前目标**: 用 `delivered_at` 和 Java 确定性代码实现退款资格评估，统一七天窗口、剩余可退金额和自动审批上限，不信任模型金额或资格结论。
- **来源锚点**: 当前分支 `feat/core-api-refund-policy`；基点/远程 main `f58a2d25678d34c205c203faee8484b240f01171`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含退款查询 PR #8 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `RefundPolicyController`、`RefundPolicyService`、`RefundPolicyServiceImpl`、`RefundEligibilityResponse`、`RefundPolicyProperties`、`RefundPolicyConfig`。
  - `Order` 和 `OrderMapper` 已映射 `delivered_at`，订单原查询响应字段未改。
  - `RefundRecordMapper` 新增已成功及处理中退款金额聚合；新增固定时钟单元测试和真实 PostgreSQL 政策接口测试。
  - 更新 `sql/init.sql`、`sql/migrations/20261225_add_delivered_at_to_orders.sql`、迁移 README、`.env.example`、项目 README 和测试订单表结构。
- **接口与确定性规则**:
  - `GET /api/orders/{orderNo}/refund-eligibility` 只读评估，不创建或执行退款，沿用订单 ADMIN/APPROVER/VIEWER 鉴权。
  - 决策为 `ELIGIBLE`、`REJECTED`、`REVIEW_REQUIRED`，并返回 reasonCode、订单总额、已占用金额、剩余可退金额、自动审批上限和签收截止时间。
  - 仅 COMPLETED 订单进入七天无理由基线；签收时间缺失或先于下单/晚于当前时间时转人工。
  - 所有时间转 Instant 比较；恰好签收后七天整仍通过，超过截止时刻返回 `DELIVERY_WINDOW_EXPIRED`。
  - 非 CNY 转人工；剩余可退金额小于等于零时拒绝；大于默认 500 CNY 自动审批上限时转人工，恰好 500 通过。
  - `SUCCEEDED/EVALUATING/PENDING_APPROVAL/APPROVED/EXECUTING` 占用退款额度，拒绝、失败、取消状态不占用，剩余金额最低为零。
- **数据库升级**:
  - `orders.delivered_at TIMESTAMPTZ` 可空，未签收订单允许 NULL；新增加签收时间不得早于下单时间的 CHECK。
  - 新库 `init.sql` 演示订单使用下单 10 天前、签收 5 天前；已有库迁移仅对演示订单补签收时间，正式订单仍需真实签收事件。
  - 本地已有库迁移连续执行两次均成功；`delivered_at` 类型为 timestamp with time zone。
  - 完整 `init.sql` 已在临时空数据库执行成功，演示签收种子存在；临时数据库已删除。
- **已验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：BUILD SUCCESS；Tests run 35、Failures 0、Errors 0、Skipped 0。
  - 固定 UTC 时钟单元测试 13 个：窗口内、恰好七天、超期、缺失/过去/未来异常时间、金额上限、剩余额度、币种、订单状态和未知订单。
  - 真实 PostgreSQL 政策接口测试 4 个：正常评估、只扣占用状态金额、未知订单、匿名 401；既有 18 个测试全部通过。
  - 本地手动 API：初始 `ELIGIBLE/OK`；签收时间置空后 `REVIEW_REQUIRED/DELIVERY_TIME_REQUIRED`；签收 8 天前后 `REJECTED/DELIVERY_WINDOW_EXPIRED`。
  - 未知订单 404、匿名 401；演示签收时间已恢复，Java 服务已停止。
- **明确未做**:
  - 未实现退款申请、执行、审批、商品完好判断或完整七天无理由政策；ELIGIBLE 仅表示通过当前确定性基线。

## 2. 关键决策与原因（Decisions & Why）

- **显式 delivered_at**: 不能用 ordered_at 代替签收时间，避免错误计算七天窗口。
- **Java＋PostgreSQL 裁决**: 金额和资格由确定性代码读取数据库重新计算，为后续 ID-Only 退款申请提供基础。
- **占用中金额也扣减**: 防止已有处理中退款时仍把订单总额当成可退金额。
- **可空签收时间＋转人工**: 数据不足时不自动通过；异常时间同样 fail closed。
- **显式迁移脚本**: 兼顾新库和已有数据卷，不引入新迁移中间件，也不通过删除数据卷升级。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 使用 ordered_at 计算“签收后七天” —— 业务含义不同，已新增 delivered_at。
- ❌ 缺少 delivered_at 时默认符合七天规则 —— 当前返回 REVIEW_REQUIRED。
- ❌ 只修改 init.sql 就声称已有库完成升级 —— 已提供并重复执行独立迁移 SQL。
- ❌ 按订单总额判断可退金额 —— 已扣除成功及处理中退款占用金额。
- ❌ 把 ELIGIBLE 当成已自动退款 —— 当前接口只读，后续申请仍须重新裁决。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/refund/service/impl/RefundPolicyServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/refund/mapper/RefundRecordMapper.java`
  - `apps/core-api/src/main/java/com/actionflow/core/config/RefundPolicyProperties.java`
  - `sql/migrations/20261225_add_delivered_at_to_orders.sql`
  - `apps/core-api/src/test/java/com/actionflow/core/refund/service/impl/RefundPolicyServiceImplTest.java`
  - `apps/core-api/src/test/java/com/actionflow/core/refund/controller/RefundPolicyIntegrationTest.java`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、临时数据库、Token 或 `target/`。
  2. 用户提交，建议 `feat(core-api): 新增确定性退款资格评估`，再推送并创建 PR。
  3. PR 记录 35 个测试、迁移重复执行、空库初始化和三种手动决策证据；用户自审并合并。
  4. 合并后从最新 main 创建 `feat/core-api-refund-request`，实现 ID-Only 申请、幂等和事务，必须重新调用 Java 确定性政策。
