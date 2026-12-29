# Session Handoff

- **更新时间**: 2026-12-29 22:35
- **当前目标**: 将 Java 21、Python 3.11、uv、消融报告可复现检查接入 GitHub Actions，保证测试不依赖本地或生产密钥，不在 2C2G 上构建。
- **来源锚点**: 当前分支 `chore/github-actions-ci`；基点/远程 main `ceca261bba170e061f98be1a9fe703869501c06f`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 Outbox PR #20 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `.github/workflows/ci.yml`，更新 README、`docs/ARCHITECTURE.md` 和本交接文件。
  - 未修改 Java、Python、数据库或生产部署代码。
- **CI 工作流**:
  - 触发条件：main 分支 push 和 PR；`contents: read` 权限；按 workflow/ref 并发取消旧运行。
  - `core-api`：ubuntu-latest、Java 21、actions/setup-java、Maven Wrapper `./mvnw --no-transfer-progress clean test`，缓存依赖路径 `apps/core-api/pom.xml`。
  - `agent-engine`：ubuntu-latest、Python 3.11、uv 0.14.0、`uv sync --dev`、`uv run pytest -q`，缓存依赖路径 `apps/agent-engine/pyproject.toml`。
  - Python 额外执行 `uv run python -m eval.run_ablation`，随后 `git diff --exit-code` 检查 `report.json` 与 `REPORT.md` 是否可复现。
  - GitHub 的 Docker 可运行 Java Testcontainers；Python 测试不依赖真实 OpenAI、公司 Maven、生产数据库或生产凭据。
  - `docs/ARCHITECTURE.md` 已更新：GitHub Actions 用于测试，不属于部署；Nginx/Langfuse/TCR/云部署仍暂缓。
- **本地验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：61 passed、0 failed、0 skipped。
  - `.\.venv\Scripts\python.exe -m pytest -q`：77 passed、0 failed、0 skipped。
  - `python -m eval.run_ablation` 前后 SHA256 一致，report_reproducible=True；hash=9D1E4EFE546A88DDAF23713586BCB2B18202C96D4DEF12511F0CC454E1770752。
  - 使用 PyYAML 解析 `.github/workflows/ci.yml`，jobs=core-api,agent-engine。
  - GitHub Actions 尚未实际运行；需 PR 创建后观察首次运行，不能提前声称 CI 通过。
- **明确未做**:
  - 未接入部署、镜像构建、TCR、Nginx、Langfuse Cloud 或云服务器；2C2G 仍只拉取镜像。

## 2. 关键决策与原因（Decisions & Why）

- **Java/Python 独立任务**: 依赖、运行目录和失败定位清晰，避免在一个大脚本里混合两套环境。
- **显式缓存依赖路径**: 根目录没有 pom.xml/pyproject.toml，必须从子目录读取，避免 setup-java/setup-python 缓存初始化失败。
- **无密钥测试**: Java 使用 Testcontainers，Python 使用假网关和离线规则，CI 不读取真实 OpenAI 或生产凭据。
- **报告可复现检查**: 防止消融报告由手工修改而非生成器生成，避免结果与数据集不一致。
- **本地验证与 CI 状态分离**: 当前只证明本地命令通过，GitHub 首次运行结果必须等待 PR。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 缓存路径指向仓库根目录 —— 已显式改为子模块依赖文件。
- ❌ 在 2C2G 服务器执行 Maven/uv 构建 —— 测试全部放 GitHub，服务器仍只拉镜像。
- ❌ 依赖真实 OpenAI/公司仓库才能过 CI —— Java 使用容器，Python 使用假适配器和离线数据。
- ❌ 未观察 GitHub 首次运行就声称 CI 通过 —— 当前明确记录为待 PR 触发。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `.github/workflows/ci.yml`
  - `README.md`（CI 任务和触发方式）
  - `docs/ARCHITECTURE.md`（CI 与部署边界）
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Token、构建产物或真实凭据。
  2. 用户提交，建议 `chore(ci): 接入 Java 与 Python 测试`，再推送并创建 PR。
  3. 创建 PR 后观察 GitHub Actions 两个任务，记录首次运行结果；若有失败按日志修复，不把本地通过等同于 CI 通过。
  4. 后续再进行前端 SSE/HITL 展示迭代，保持小 PR 和相同测试纪律。
