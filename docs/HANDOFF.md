# Session Handoff

- **更新时间**: 2026-12-28 22:45
- **当前目标**: 实现动态工具 Top-K，只优化候选排序，不扩大白名单、不删除权限/政策/人工兜底，并用同一批评测场景验证强制工具召回。
- **来源锚点**: 当前分支 `feat/agent-engine-tool-topk`；基点/远程 main `fa31bd7585bfa796ccd4e66911218b7a7cbcf42b`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 guarded-refund PR #16 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `harness/topk.py`、`agent_engine/tools/schemas.py` 和 `main.py` 的 `/api/tools/select`。
  - 新增 `tests/test_tool_topk.py` 和 README Top-K 说明；未修改 Java、数据库或退款执行逻辑。
- **选择与权限边界**:
  - `ToolDescriptor` 描述工具意图、关键词、agent_allowed、只读标识和基础分。
  - `ToolSelector` 仅按 intent 匹配、关键词命中和只读优先级排序，不使用模型决定权限。
  - `ORDER_STATUS` 强制 order.get；`REFUND_PROGRESS` 强制 refund.progress；`POLICY_QUESTION` 强制 policy.search。
  - `REFUND_REQUEST` 强制 policy.search＋approval.review；`REVIEW_REQUIRED` 强制 approval.review。
  - `approval.decide` 的 agent_allowed=false，任何 Top-K 都不会返回给 Agent。
  - 强制工具可超过 top_k 保留，防止 topK=1 时删除人工兜底；外部 allowedTools 只会缩小候选，不会被补回。
  - `ToolSelectionResponse` 返回 tools、requiredTools、truncated 和 candidatesConsidered，便于解释裁剪。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：59 passed、0 failed、0 skipped。
  - 9 个评测场景（订单、退款进度、政策、申请、超时、低置信度）的强制工具召回率为 100%。
  - 测试覆盖强制工具不被裁剪、白名单不可扩张、approval.decide 不开放、非法 intent/topK 和 API。
  - 真实 API：REFUND_REQUEST/topK=1 返回 policy.search＋approval.review，candidatesConsidered=5、truncated=true；ORDER_STATUS 返回 order.get；allowedTools=policy.search 时仅返回 policy.search。
  - 最新运行有 1 条 LangChainPendingDeprecationWarning，未隐藏；FastAPI 已停止，8000 无监听。
- **明确未做**:
  - 未实现完整 50–80 条消融数据集、延迟/Token 对照或工具执行成功率提升声明；100% 仅指强制规则召回。

## 2. 关键决策与原因（Decisions & Why）

- **选择规则确定性**: 当前使用 intent＋关键词即可解释，不为了 Top-K 额外引入模型分类成本。
- **强制工具独立于排序**: 白名单和人工兜底不由分数决定，避免优化裁掉安全路径。
- **审批决定永远排除**: Agent 可创建人工复核，但不能直接批准或拒绝，保持 HITL 权限边界。
- **召回只评价必需工具**: 不宣称整体业务效果提升，后续 Eval 将比较安全性、成功率、延迟和 Token。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 按分数简单取前 K 个工具 —— 会删除政策或人工复核；强制集合必须保留。
- ❌ 让 allowedTools 覆盖 agent_allowed=false —— 外部白名单只能缩小权限，不能扩大。
- ❌ 把 Top-K 召回 100% 写成业务成功率提升 —— 当前只验证必需工具召回。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/harness/topk.py`（目录、评分、强制选择和截断）
  - `apps/agent-engine/agent_engine/tools/schemas.py`（选择 API 模型）
  - `apps/agent-engine/agent_engine/main.py`（/api/tools/select）
  - `apps/agent-engine/tests/test_tool_topk.py`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token 或缓存。
  2. 用户提交，建议 `feat(agent-engine): 新增动态工具 Top-K 选择`，再推送并创建 PR。
  3. PR 记录 59 passed、9 场景强制召回 100%、真实 API 强制/白名单行为和 LangChain 警告；用户自审并合并。
  4. 合并后进入 `test/agent-engine-eval-dataset`：准备 50–80 条脱敏用例及 schema 校验，覆盖正常小额、大额、超期、注入、超时和重复提交，不在本 PR 宣称提升。
