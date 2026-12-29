# 数据库迁移

`sql/init.sql` 只初始化新数据卷。已有本地数据库按文件名顺序手动执行本目录 SQL，不要通过删除数据卷完成升级。

在仓库根目录执行指定迁移：

```powershell
Get-Content -Raw sql/migrations/20261225_add_delivered_at_to_orders.sql |
    docker compose --env-file .env -f deploy/docker-compose.dev.yml exec -T postgres psql -v ON_ERROR_STOP=1 -U actionflow -d actionflow
```

`20261225_add_delivered_at_to_orders.sql` 为订单增加可空签收时间和时间先后约束，并为现有演示订单补充签收时间。正式业务订单应根据真实签收事件写入，不能使用演示时间代替。

`20261227_align_policy_embedding_dimension.sql` 将 embedding 从 1536 调整为实测的 BGE-M3 1024 维。执行前必须确认 `policy_chunks.embedding` 全为 NULL；若已有向量，脚本会失败而不是静默删除数据。已有业务向量应先备份并重新生成。

`20261228_allow_generic_approval_reviews.sql` 允许 approval_tickets.refund_id 为 NULL，用于工具失败、低置信度等尚未形成退款单的通用人工复核。通用工单使用确定性 ticket_no 去重，不伪造退款记录；已有退款审批的 refund_id 和状态机保持不变。

`20261229_add_refund_outbox.sql` 增加退款 outbox_events 与内部 notification_deliveries。业务状态与事件同事务提交，消费者按 event_id 幂等写入内部投递记录。处理器默认关闭，仅在 OUTBOX_ENABLED=true 时执行，不引入 MQ 或外部通知服务。
