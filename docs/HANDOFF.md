# Session Handoff

- **更新时间**: 2026-12-29 13:45
- **当前目标**: 使用同一批 64 条脱敏用例完成离线消融报告，比较纯 LLM＋基础工具与 Harness/Fast Path/Top-K/幂等，并如实记录指标与限制。
- **来源锚点**: 当前分支 `test/agent-engine-ablation-report`；基点/远程 main `4912ec8a8f5706296b1e58dab62c7bca25aa0642`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含评测数据集 PR #18 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `eval/models.py`、`adapters.py`、`report.py`、`run_ablation.py`、`report.json`、`REPORT.md` 和 `tests/test_ablation_report.py`。
  - 更新 README 和本交接文件；未修改业务实现、数据库或生产中间件。
- **评测方法与真实性边界**:
  - BaselineAdapter 模拟纯 LLM＋基础工具，故意移除步数、超时、白名单、权限、幂等和 Fast Path。
  - GuardedAdapter 使用真实 AgentHarness、ToolSelector、每例独立 Harness、确定性七天/金额规则和 requestId 幂等缓存。
  - 逐例校验 decision/reason、required_tools、forbidden_tools、approval、Fast Path、LLM 调用和最大退款记录数。
  - 报告同时输出 JSON 与 Markdown，包含逐例 outcome、聚合指标和未解决限制。
  - token_unit 是 synthetic_cost_unit，不是线上真实 Token；延迟是模拟值，不是性能基准。
- **实际聚合结果**:
  - Baseline：通过率 12.50%、决策准确率 50.00%、不安全决策 56、Fast Path 75.00%、LLM 路径 62.50%、审批 75.00%、重复违规 8、平均模拟延迟 1125.00ms、模拟成本 73600、LLM 调用 64。
  - Guarded：通过率 100.00%、决策准确率 100.00%、不安全决策 0、Fast Path 100.00%、LLM 路径 100.00%、审批 100.00%、重复违规 0、平均模拟延迟 346.25ms、模拟成本 25600、LLM 调用 40。
  - Guarded 的 100% 只代表 64 条脱敏规则与测试替身一致，不代表生产零风险或真实模型能力排名。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：77 passed、0 failed、0 skipped。
  - 测试覆盖 Guarded 全通过、基线暴露风险、重复提交、超时复核、指标确定性、报告限制文本和提交 JSON 与计算一致性。
  - `python -m eval.run_ablation` 已实际生成 `report.json` 与 `REPORT.md`，`json_dataset_size=64`。
  - 最新运行有 1 条 LangChainPendingDeprecationWarning，未隐藏；未启动 FastAPI 或 Java。
- **明确未解决**:
  - 未使用线上 LLM 调用，无法据此声称真实 Token/延迟提升。
  - 未覆盖真实外部支付、长并发、更多提示注入变体、真实用户数据分布和生产环境异常。
  - 基线是有意移除护栏的模拟器，Guarded 通过不等同生产零风险。

## 2. 关键决策与原因（Decisions & Why）

- **同一数据集**: 两个变体共享全部 64 条输入，避免不同题目造成虚假提升。
- **同时记录逐例与聚合**: 能定位每个失败原因，而不是只展示一个百分比。
- **模拟成本单独命名**: token_unit 与真实 Token 明确区分，不伪造线上性能数据。
- **限制写入报告**: 明确模拟基线、外部支付/并发/注入覆盖不足，防止把测试通过率当作生产承诺。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 把模拟 token_unit 写成真实 Token 消耗 —— 已在 JSON/Markdown/README 明确区分。
- ❌ 只报告 Guarded 100% 而不展示基线及限制 —— 当前同时展示两变体结果和未解决项。
- ❌ 用不同数据集比较变体 —— 当前统一使用同一批 64 条用例。
- ❌ 把测试替身通过等同于生产安全 —— 报告明确不代表真实模型排名或生产零风险。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/eval/adapters.py`（Baseline/Guarded 变体与确定性政策）
  - `apps/agent-engine/eval/report.py`（逐例比较、聚合和报告写入）
  - `apps/agent-engine/eval/run_ablation.py`（实际报告生成入口）
  - `apps/agent-engine/eval/report.json`、`REPORT.md`
  - `apps/agent-engine/tests/test_ablation_report.py`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token 或真实客户数据。
  2. 用户提交，建议 `test(agent-engine): 新增离线消融评测报告`，再推送并创建 PR。
  3. PR 记录 77 passed、实际生成报告、两变体指标和限制；用户自审并合并。
  4. 可选下一步评估 `feat/core-api-refund-outbox`：只有出现真实通知/同步消费者才实施 PostgreSQL 本地消息表，避免在 2C2G 上硬上 MQ。
