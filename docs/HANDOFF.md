# Session Handoff

- **更新时间**: 2026-12-29 22:05
- **当前目标**: 以 PostgreSQL 本地 Outbox 实现退款状态事件与内部通知幂等投递，保持 2C2G 轻量部署并明确不接入外部通知渠道。
- **来源锚点**: 当前分支 `feat/core-api-refund-outbox`；基点/远程 main `b56aff8b861aef5aba0e4890fa8d1b2beb68388d`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含消融报告 PR #19 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `outbox/entity`、`mapper`、`service`、`service/impl` 与 `OutboxIntegrationTest`。
  - 新增 `outbox_events` 与 `notification_deliveries` 表、初始化脚本和 `20261229_add_refund_outbox.sql`。
  - `RefundApplicationServiceImpl` 在退款写入事务内记录事件；`ApprovalTicketServiceImpl` 在人工决定事务内记录事件。
  - `CoreApiApplication` 增加 `@EnableScheduling`，`application.yml` 增加 outbox.enabled/poll-delay/batch-size/retry-delay 配置，默认 enabled=false。
  - 更新 `docs/ARCHITECTURE.md`、README、迁移 README 和本交接文件。
- **一致性与投递边界**:
  - 退款状态与 Outbox 事件在同一事务提交；插入失败时业务、幂等日志和事件整体回滚。
  - `dedupe_key=refund:<refundNo>:<status>` 防止同状态重复事件。
  - `OutboxProcessor` 每次小批量处理，使用 `FOR UPDATE SKIP LOCKED` 避免并发领取。
  - `notification_deliveries` 以 `event_id` 唯一约束保证重复执行、重试和并发投递不重复。
  - 失败记录 FAILED、attempts、last_error、next_attempt_at，达到时间后重试；成功更新 DELIVERED/delivered_at。
  - `notification_deliveries` 是内部投递记录，不代表短信、邮件、Webhook、MQ 或外部 exactly-once。
  - 处理器默认关闭，只有 OUTBOX_ENABLED=true 才启用；没有新增中间件或常驻新服务。
- **已验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：61 passed、0 failed、0 skipped。
  - 覆盖申请事件、审批事件、重复处理幂等、失败重试、并发只投一次、outbox 插入失败整体回滚。
  - 本地执行 `20261229_add_refund_outbox.sql` 后 outbox_events 存在；完整 init.sql 在临时空库验证两张表，临时库已删除。
  - 本地 OUTBOX_ENABLED=true、poll-delay=1000ms、retry-delay=1s：PENDING_APPROVAL 与 APPROVED 两事件均 DELIVERED，attempts=0，内部通知记录=2。
  - 真实事件去重键为 `refund:<refundNo>:PENDING_APPROVAL` 和 `refund:<refundNo>:APPROVED`，测试后通知、事件、工单、退款和幂等日志均已清理，订单金额恢复 199。
  - Java 已停止，8080 无监听；PostgreSQL/Redis 保持运行。
- **明确未做**:
  - 未实现外部 Webhook、短信、邮件、MQ、对账/保留期清理任务或派生索引同步；内部幂等不等于外部端到端 exactly-once。

## 2. 关键决策与原因（Decisions & Why）

- **具体内部消费者**: 通过 notification_deliveries 提供真实可测的本地投递，不虚构外部通知能力。
- **业务事务内写事件**: 避免先改状态后出现事件丢失，outbox 失败则业务整体回滚。
- **数据库唯一约束＋行锁**: dedupe_key 防重复事件，SKIP LOCKED 防并发领取，event_id 防重复通知。
- **默认关闭处理器**: 只在明确启用时产生调度负担，符合 2C2G 和不新增中间件约束。
- **可选能力而非生产基线**: 外部渠道、对账和保留期继续单独评审，不提前扩大范围。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 只做事件表、没有真实消费者 —— 当前以内部 notification_deliveries 验证完整投递，不宣称外部通知。
- ❌ 事件投递与业务状态分两个事务 —— 当前同事务，outbox 插入失败已验证整体回滚。
- ❌ 用定时任务代替幂等约束 —— 仍由 dedupe_key 和 event_id 唯一约束兜底。
- ❌ 把内部通知记录说成外部通知送达 —— README/架构明确不代表外部渠道或端到端 exactly-once。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/outbox/service/impl/OutboxServiceImpl.java`
  - `apps/core-api/src/main/java/com/actionflow/core/outbox/service/impl/OutboxProcessor.java`
  - `apps/core-api/src/main/java/com/actionflow/core/outbox/service/impl/DatabaseNotificationDispatcher.java`
  - `apps/core-api/src/main/java/com/actionflow/core/outbox/mapper/OutboxEventMapper.java`
  - `apps/core-api/src/test/java/com/actionflow/core/outbox/service/impl/OutboxIntegrationTest.java`
  - `sql/migrations/20261229_add_refund_outbox.sql`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、Token、测试事件、测试通知或 `target/`。
  2. 用户提交，建议 `feat(core-api): 新增退款 Outbox 与幂等投递`，再推送并创建 PR。
  3. PR 记录 61 passed、事务/回滚/重试/并发证据、真实定时两事件投递和清理证据，同时注明内部消费者限制；用户自审并合并。
  4. 下一步进入 `chore/github-actions-ci`：将 Java 与 Python 测试接入 CI，保持构建在 GitHub 而不是 2C2G 服务器执行。
