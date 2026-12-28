# Session Handoff

- **更新时间**: 2026-12-28 14:40
- **当前目标**: 建立轻量 Agent Harness 核心，提供最大步数、单次/总超时、工具白名单、Pydantic 强校验、有限重试、连续失败阻断和 audit_tool_calls 前后审计。
- **来源锚点**: 当前分支 `feat/agent-engine-harness-core`；基点/远程 main `26f9c55d87e891f99a4cf8051af59588950508c3`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含只读 LangGraph PR #14 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `apps/agent-engine/harness/models.py`、`errors.py`、`audit.py`、`core.py` 和 `tests/test_harness.py`。
  - 更新 README 和本交接文件；未修改 Java、数据库表结构、Agent 图节点或生产中间件。
- **核心执行边界**:
  - `AgentHarness` 每次运行生成独立 trace_id，支持 thread_id、逻辑步数、总截止时间和连续失败状态。
  - 白名单外工具直接 BLOCKED；Pydantic 校验前额外检查字段集合，避免默认忽略 amount/eligible 等注入字段。
  - `HarnessLimits` 拒绝零/负步数、超时和连续失败阈值，max_retries 必须非负。
  - 每次真实尝试先写 STARTED，再更新 SUCCEEDED/FAILED 和 latency_ms；未执行工具直接写 BLOCKED，latency_ms=0。
  - 每次尝试使用新 tool_call_id、共享 trace_id；只有幂等工具且异常属于声明的瞬时异常类型时才在限制内重试。
  - 超时使用 asyncio.wait_for，单次取 per_call_timeout 与剩余总时限的较小值；处理器必须响应取消。
  - 总时限到期、超过 max_steps 或连续失败达到阈值后，后续调用 BLOCKED，不静默放行。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：41 passed、0 failed、0 skipped。
  - 测试覆盖成功审计、白名单、额外字段、幂等重试、非幂等不重试、单次超时、总时限、最大步数、连续失败和非法配置。
  - 总时限测试使用明确过期截止时间，避免 Windows 毫秒级定时器精度造成不稳定。
  - 真实 PostgreSQL 执行成功工具与未知工具：audit_tool_calls 分别记录 SUCCEEDED（latency_ms=78）和 BLOCKED（latency_ms=0），测试后已删除 2 行。
  - 最新运行有 1 条 LangChainPendingDeprecationWarning，未隐藏；FastAPI 未启动，PostgreSQL/Redis 保持运行。
- **明确未做**:
  - 未把 Harness 接入真实退款申请/审批/执行，未实现 approval_tickets 自动降级、动态 Top-K 或通用重试中间件。

## 2. 关键决策与原因（Decisions & Why）

- **核心保持轻量**: 核心只负责执行和审计，不引入新的 Agent 框架或通用工作流引擎。
- **逻辑步数与尝试分离**: execute 计算逻辑步数，重试单独受 max_retries 约束，避免误解审计中的 tool_call_id。
- **拒绝额外字段**: 不依赖模型配置是否 extra=forbid，Harness 主动校验字段集合，防止金额/资格注入。
- **审计按尝试记录**: 每次重试都有独立 tool_call_id，同一 trace_id 可还原完整失败与成功链路。
- **测试与生产审计解耦**: 单测使用内存审计，真实实现复用现有 audit_tool_calls 表和小型异步连接池。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 只依赖 Pydantic 默认 extra 行为 —— 可能忽略注入字段，已显式拒绝额外键。
- ❌ 对所有异常都重试 —— 只有幂等工具＋声明瞬时异常才允许，业务/校验/越权错误不重试。
- ❌ 所有尝试复用同一 tool_call_id —— 会违反唯一约束；当前每次尝试 UUID 独立，finish 更新对应行。
- ❌ 用极短 sleep 证明总时限 —— Windows 定时器精度会导致测试不稳定，改为明确设置过期 deadline。
- ❌ 现在就把真实退款写工具接入图 —— 本 PR 只用假工具，下一 PR 单独处理 guarded-refund。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/harness/core.py`（执行、超时、重试和失败状态）
  - `apps/agent-engine/harness/models.py`（ToolSpec、HarnessLimits、ToolResult）
  - `apps/agent-engine/harness/audit.py`（PostgreSQL 审计实现）
  - `apps/agent-engine/tests/test_harness.py`
  - `README.md`（Harness 职责与调用示例）
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token、测试审计行或缓存。
  2. 用户提交，建议 `feat(agent-engine): 新增轻量 Agent Harness 核心`，再推送并创建 PR。
  3. PR 记录 41 passed、真实 audit_tool_calls 成功/BLOCKED 和清理证据，注明 LangChain 警告；用户自审并合并。
  4. 合并后进入 `feat/agent-engine-guarded-refund`：仅通过 Harness 调 Java 写接口，接入 approval_tickets 降级、幂等、超时未知结果禁重试和重复提交防护。
