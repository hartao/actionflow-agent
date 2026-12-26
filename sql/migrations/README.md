# 数据库迁移

`sql/init.sql` 只初始化新数据卷。已有本地数据库按文件名顺序手动执行本目录 SQL，不要通过删除数据卷完成升级。

在仓库根目录执行指定迁移：

```powershell
Get-Content -Raw sql/migrations/20261225_add_delivered_at_to_orders.sql |
    docker compose --env-file .env -f deploy/docker-compose.dev.yml exec -T postgres psql -v ON_ERROR_STOP=1 -U actionflow -d actionflow
```

`20261225_add_delivered_at_to_orders.sql` 为订单增加可空签收时间和时间先后约束，并为现有演示订单补充签收时间。正式业务订单应根据真实签收事件写入，不能使用演示时间代替。
