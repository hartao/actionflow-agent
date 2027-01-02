# 架构决策

## 已批准的基线

- 模块化 Java 单体：Java 21、Spring MVC 和虚拟线程。
- Python 编排：FastAPI、LangGraph 和 PostgreSQL Checkpointer。
- 单个 PostgreSQL 16 实例承载业务数据、检查点和基线政策检索。
- Redis 7 用于分布式锁和基于 Lua 的 TPM 限流。
- 本机 Docker 只运行 PostgreSQL 和 Redis；Java 与 Python 在宿主机运行。
- 2C2G 服务器只拉取镜像，禁止在服务器执行 Maven 构建或 Docker 构建。

## 生产部署基线

- core-api 与 agent-engine 使用独立 Dockerfile 构建镜像，应用镜像推送 GHCR；Docker Hub 基础镜像通过腾讯云镜像源拉取。
- 生产 Compose 管理 PostgreSQL、Redis、core-api、agent-engine、健康检查、日志上限、内存限制和持久化数据卷。服务器只拉取镜像，禁止 Maven/Docker 构建。
- Python 本地默认监听 `127.0.0.1`，生产容器通过 `AGENT_ENGINE_HOST=0.0.0.0` 允许内部 Java 调用。数据库、Redis 和 Python 不发布公网端口，只发布 core-api，并由云安全组限制来源 IP。
- 生产账号使用一次性 `bootstrap` Profile 初始化：人类管理员为 ADMIN，Python 服务账号为 APPROVER。已有账号不得被重置密码或角色，初始化完成后删除初始化凭据。
- 当前部署目标是受限 IP 的私有演示，不等同于公开生产上线。HTTPS、登录限流、令牌撤销/刷新、订单归属和监控告警仍是公开使用前的必要安全能力。
## 交易型 Agent 护栏

- 使用双执行通道。订单状态、退款进度等确定性只读请求走 Fast Path，直接调用 Java API；只有政策判断、复合纠纷和高风险流程才进入 LangGraph Agent Path。任何通道都不得绕过 Java 权限校验或业务规则。
- Java 是退款资格、可退金额、退款上限、期限和状态流转的唯一裁决方。Agent 工具只接收 `order_no`、`reason_code`、`request_id` 等业务编号与枚举；模型给出的金额或资格结论一律不作为可信输入。
- Python Agent Harness 是轻量执行封装，不是新框架。在开放任何交易写工具之前，必须具备最大步数、单次调用与总超时、工具白名单、Pydantic 入参校验和有限重试。
- 只对幂等操作的瞬时故障进行重试。参数校验、越权和业务拒绝不得自动重试；写操作超时后结果未知时，不得盲目重复写入。
- 每次工具调用尝试都写入 `audit_tool_calls`，记录 trace 与调用标识、终态或 `BLOCKED` 状态，以及可获得的耗时。被拦截的调用不得到达底层工具。
- 越权、超限、连续失败或低置信度必须按失败关闭原则进入人工复核流程，不得静默放行并继续自动退款。
- 使用同一批脱敏数据集和明确的消融对照评测变更。如实记录安全性、任务成功率、延迟、Token 消耗和重复写入情况，同时记录未解决的失败，不得声称未经实测的提升。

## 检索学习路线

PostgreSQL 始终是政策真相源和生产兜底方案。后续里程碑只在本机增加可选学习 Profile：

1. Elasticsearch：中文词法检索、BM25、高亮和重建索引。
2. Milvus：稠密向量召回和 HNSW 调优。
3. RRF 融合，以及统一评测 Recall@K、MRR/nDCG、延迟和内存。

Elasticsearch 和 Milvus 都是派生索引，不是独立的政策真相源。检索不完整或置信度不足时必须转人工审批，不得自动退款。
PostgreSQL 基线不得把 `simple` 全文检索作为唯一的中文检索策略。应使用向量检索并结合关键词或规则兜底；写入向量或固定表结构维度之前，必须实测所用 embedding 模型的真实维度。

## 可选事务型 Outbox

PostgreSQL Outbox 是可选能力，当前具体的内部消费者为 `notification_deliveries`。仅在 `OUTBOX_ENABLED=true` 时处理内部通知记录，不宣称已接入短信、邮件、Webhook 或 MQ。退款通知与未来的派生索引同步应复用同一套设计，不得分别建设两套机制。

- 业务状态变更与 Outbox 事件必须在同一个本地事务中提交。
- 复用现有 Java 进程进行有界定时轮询，不增加消息队列或其他生产常驻服务。
- 投递必须幂等，并提供重试、对账和保留期清理机制。
- 处理器默认关闭，只在存在真实消费者时启用，不纳入初始 2C2G 生产基线。
## 暂缓项

Nginx、Langfuse Cloud 和腾讯云 TCR 不纳入当前部署基线；应用镜像使用 GHCR。GitHub Actions 已用于 Java/Python 测试，镜像构建与推送按部署文档执行。
