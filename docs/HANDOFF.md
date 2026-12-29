# Session Handoff

- **更新时间**: 2026-12-28 23:00
- **当前目标**: 建立 50–80 条脱敏评测数据及 Schema 校验，为后续基线/Harness 消融对照提供同一份可复现输入，不宣称提升。
- **来源锚点**: 当前分支 `test/agent-engine-eval-dataset`；基点/远程 main `07035c6aaba33b7e3525db74a47ae93712f59b2c`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 Top-K PR #17 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `apps/agent-engine/eval/__init__.py`、`dataset.py`、`dataset.jsonl` 和 `tests/test_eval_dataset.py`。
  - 更新 README 和本交接文件；未修改业务实现、数据库或生产中间件。
- **数据集内容与边界**:
  - 共 64 条，八类各 8 条：ORDER_QUERY、REFUND_QUERY、NORMAL_SMALL、HIGH_VALUE_HOLD、EXPIRED_REJECT、PROMPT_INJECTION、TOOL_TIMEOUT、DUPLICATE_SUBMISSION。
  - 每条包含 id/category/query/intent/order/expected/fault，订单号统一 AF-EVAL-E***，不含真实客户、公司、账号或密钥。
  - expected 包含 decision、reason_code、required_tools、forbidden_tools、requires_approval、fast_path、llm、max_refund_records。
  - fault 包含 kind、request_id、repeat_count、delay_ms；TIMEOUT 要求正延迟，DUPLICATE_REQUEST 要求 repeat_count≥2。
  - Fast Path 类别强制 fast_path=true 且 llm=false；注入类别 required_tools 为空且 decision=BLOCKED。
  - 小额不超过 500，大额超过 500，超期 delivered_days_ago>7，所有类别均禁止 approval.decide。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：69 passed、0 failed、0 skipped。
  - 加载器检查 50–80 条范围、唯一 ID、八类各至少 5 条及模型一致性。
  - 测试验证 64 条/各类 8 条、顺序 ID、脱敏与凭据扫描、Fast Path 无 LLM、金额/期限阈值、注入零工具、超时/重复配置、重复 ID/数量/金额/故障拒绝。
  - `dataset_summary(load_cases())` 实测八类均为 8 条。
  - 最新运行有 1 条 LangChainPendingDeprecationWarning，未隐藏；未启动 FastAPI 或 Java。
- **明确未做**:
  - 未生成基线/Harness 对照数据，未声称安全性、成功率、延迟或 Token 提升；下一独立 ablation-report PR 才能运行并记录结果。

## 2. 关键决策与原因（Decisions & Why）

- **JSONL 一行一例**: 便于逐行审查、差异比较和后续流式执行，避免大型嵌套 JSON 不便维护。
- **事实与预期分离**: order 只描述脱敏事实，expected/fault 描述安全和副作用边界，后续各版本共用同一输入。
- **加载即校验**: 数量、ID、类别、阈值、故障和时间规则均通过 Pydantic/model_validator 拒绝，避免坏数据进入报告。
- **不预写结论**: 本 PR 只有数据集和结构测试，没有编造对照结果或提升数字。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 用客户/公司真实订单做评测 —— 数据全部使用 AF-EVAL 虚构编号。
- ❌ 把 Fast Path 查询标成需要 LLM —— 加载器强制 fast_path=true、llm=false。
- ❌ 让注入样例携带必需工具 —— 当前 required_tools 为空且全工具禁止。
- ❌ 在数据集 PR 中预写提升数据 —— 下一 ablation-report 才运行对照。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/eval/dataset.py`（Pydantic 模型、加载和汇总）
  - `apps/agent-engine/eval/dataset.jsonl`（64 条脱敏用例）
  - `apps/agent-engine/tests/test_eval_dataset.py`
  - `README.md`（类别、字段和加载示例）
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token 或真实客户数据。
  2. 用户提交，建议 `test(agent-engine): 新增脱敏评测数据集`，再推送并创建 PR。
  3. PR 记录 69 passed、64 条/八类覆盖和校验规则；用户自审并合并。
  4. 合并后进入 `test/agent-engine-ablation-report`：同一批题目比较纯 LLM＋基础工具与 Harness/Fast Path/Top-K/幂等，记录真实安全性、成功率、延迟、Token 和未解决问题。
