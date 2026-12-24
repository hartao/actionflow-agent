# 交易型 Agent 迭代路线

本路线图只是实施计划，不代表下列功能已经完成。每个分支对应一个独立 PR，只承担一个主要职责。所有分支都从最新 `main` 创建，不得为了减少 PR 数量而合并后续阶段。现有 `chore/maven-public-settings` 已独立合并，不与本规划混改。

## 全局验收规则

- 实际运行相关的正常、失败、并发和安全测试，并在 PR 中记录可复现证据。
- 不新增中间件或高内存生产常驻服务。本机 Docker 仍只运行 PostgreSQL 和 Redis；Java 与 Python 仍在宿主机运行。
- Python 通过受控 Java API 执行业务写入，不得直接写订单或退款业务表。
- API、表结构、配置或启动方式变化时，同步更新相关文档，并提供已有本地数据库的升级路径。
- GitHub Actions、SSE 和部署工作各自使用独立支撑 PR，不得混入下列垂直切片。

## 里程碑

### 1. 文档与确定性 Java 业务底座

| 分支 | 单一职责与可测试验收 |
| --- | --- |
| `docs/transaction-agent-roadmap` | 记录已确认的架构约束和本路线图。仅修改文档，不声明未实现能力，不改业务代码。 |
| `feat/core-api-order-query` | 使用 Boot 3 MyBatis-Plus starter 接入 PostgreSQL 并实现订单查询。覆盖订单存在、不存在和数据库异常，错误响应不得泄露内部细节。 |
| `feat/core-api-auth-rbac` | 为受控 API 增加 JWT/RBAC。测试角色权限矩阵、匿名访问、无权限访问和跨用户越权边界。 |
| `feat/core-api-refund-query` | 实现退款进度只读查询，为 Fast Path 提供能力。覆盖无记录、多记录、结果排序和权限校验。 |
| `feat/core-api-refund-policy` | 增加 `delivered_at`、种子数据和已有数据库升级 SQL，实现确定性的签收期限与金额计算。覆盖签收后七天边界、时区、未签收、时间先后异常和金额上限。缺少 `delivered_at` 时不得自动通过基于签收时间的规则。 |
| `feat/core-api-refund-request` | 增加 ID-Only 退款申请接口和幂等能力。拒绝模型额外传入的金额或资格字段；相同请求重试返回相同响应；同一 `request_id` 携带不同请求体时返回冲突。所有业务裁决均由 Java 重新计算。 |
| `feat/core-api-approval-workflow` | 实现大额挂起和审批状态机。覆盖适用场景下同一退款仅一个待审批工单、并发审批、角色校验和超期确定性拒绝。实施前必须明确退款单尚未创建时的人工复核工单边界。 |

### 2. 双通道执行与检索基线

| 分支 | 单一职责与可测试验收 |
| --- | --- |
| `feat/agent-engine-fast-path` | 将明确的订单和退款进度查询直接路由到 Java。测试证明这些调用不调用 LLM、不进入 ReAct 循环、不暴露写工具；模糊输入不得被当成确定性写请求。 |
| `feat/agent-engine-policy-retrieval` | 先实测 OpenAI 兼容中转站的真实 embedding 维度，再对齐向量表结构，实现 PostgreSQL 检索和关键词/规则兜底。覆盖维度不匹配、中文长句、无结果和低置信度。不得凭空猜测模型维度为 1024。 |
| `feat/agent-engine-langgraph-readonly` | 为复杂政策问题增加只读 Agent Path，支持检查点恢复。测试通道路由、中断恢复、Prompt 注入和低置信度转人工。本阶段不注册任何退款写工具。 |

### 3. 先建立 Harness，再开放交易型 Agent 写操作

| 分支 | 单一职责与可测试验收 |
| --- | --- |
| `feat/agent-engine-harness-core` | 在 `apps/agent-engine/harness/` 实现轻量封装，提供 `max_steps`、单次与总超时、工具白名单、Pydantic 校验和有限重试。使用假工具测试硬截断、调用拦截、瞬时故障重试和不可重试失败。在合理情况下将核心控制在约 150–200 行，测试代码放在核心包之外。 |
| `feat/agent-engine-guarded-refund` | 退款申请和执行工具只能通过 Harness 调用 Java。测试越权、超限、连续失败、低置信度、超时后结果未知和重复提交；验证失败关闭并转人工、审计记录可关联，且不会重复写业务数据。 |
| `feat/agent-engine-tool-topk` | 将动态工具 Top-K 作为独立优化加入。实测工具选择召回率，并证明它不会扩大白名单，也不会移除必需的权限、政策或审批步骤。 |

### 4. 评测证据与可选一致性

| 分支 | 单一职责与可测试验收 |
| --- | --- |
| `test/agent-engine-eval-dataset` | 增加 50–80 条脱敏用例及格式校验，覆盖正常小额、大额挂起、超期拒绝、Prompt 注入、工具超时和重复提交。本 PR 只验证测试数据，不宣称任何提升。 |
| `test/agent-engine-ablation-report` | 使用同一批用例，对照纯 LLM＋基础工具，以及逐步叠加 Harness、Fast Path、Top-K 和幂等的版本。在 README 如实记录实测的安全性、成功率、延迟、Token、重试和重复副作用，并说明未解决问题。基线写工具只能连接沙箱或假适配器；生产环境不得提供关闭护栏的开关。 |
| `feat/core-api-refund-outbox`（可选） | 只有出现真实通知或同步消费者后才启动。测试业务状态与 Outbox 事件原子提交、崩溃恢复、有界重试和重复投递幂等。复用 Java 定时任务和 PostgreSQL，不增加消息队列或常驻服务。 |

## 表结构与实施前置门槛

1. `orders` 当前只有 `ordered_at`，没有 `delivered_at`。政策 PR 必须先补充该业务时间字段和有代表性的种子数据，再实现“签收后七天内”规则。
2. `policy_chunks.embedding` 当前为 `vector(1536)`。检索 PR 必须记录实测模型、非敏感端点配置名和维度，不得暴露凭据，然后对齐表结构与向量写入。维度检查失败时必须清晰报错并停止写入。
3. `content_tsvector` 当前使用 `to_tsvector('simple', ...)`。基线检索 PR 必须测试中文查询，并提供向量＋关键词/规则兜底。Elasticsearch BM25 继续保留为可选本机学习 Profile。
4. `sql/init.sql` 只会在初始化新 PostgreSQL 数据卷时执行。每次表结构变更都必须提供升级 SQL 或明确的本地重建步骤，只修改初始化脚本是不够的。
5. `audit_tool_calls.tool_call_id` 有唯一约束。一次正常调用先写入一条 `STARTED`，再更新为终态；被拦截的调用只记录拦截结果，不执行底层工具。必须明确重试次数与调用标识规则，不得把不同尝试混成含义不清的审计历史。
6. `approval_tickets.refund_id` 当前为必填。审批 PR 必须明确退款单尚未创建时如何处理失败：使用合法的既有退款复核流程，或显式评审通用化工单所需的表结构变更。不得为了满足外键而伪造退款单。
