# AGENTS.md

本文件约束本仓库内的开发者与 AI Agent。目标不是一次性生成大量代码，而是以真实工程流程完成可理解、可测试、可演示、可部署的 ActionFlow-Agent。

## 1. 协作原则

- 使用 Vibe Coding 提高反馈速度，但不接受“代码能跑却说不清原理”。
- AI 可承担脚手架、UI、CRUD、Dockerfile、CI 和测试模板等重复工作。
- 开发者必须参与并读懂核心设计：表约束、事务与幂等、Redis/Lua、限流回补、LangGraph 中断恢复、Pydantic 校验与安全边界。
- 每个迭代只解决一个清晰问题，优先完成可验证的垂直切片，避免一次性生成整个系统。
- 本项目是个人开源项目，不得冒充公司工作经历，不得加入公司源码、客户信息或未脱敏材料。

## 2. 标准开发流程

每个需求、修复或文档变更均按以下流程执行：

1. **明确需求**：说明用户故事、业务目标、范围与非目标。
2. **定义验收标准**：写出可观察、可测试的通过条件，明确异常场景。
3. **同步并创建分支**：从最新 `main` 创建功能分支，不直接在 `main` 上开发。
4. **小步实现**：先讲清设计再编码；保持提交聚焦，不做无关重构或格式化。
5. **自动化测试**：新增或更新与变更对应的测试，实际执行并记录结果。
6. **本地验证**：验证正常路径、关键失败路径和必要的并发/安全场景。
7. **检查变更**：检查 `git status`、`git diff`、`git diff --check`，排除密钥、临时文件和无关改动。
8. **提交并推送**：使用“类型(可选范围): 中文提交说明”的 Conventional Commit 格式，推送当前功能分支。
9. **创建 PR**：描述背景、方案、影响范围、测试证据、截图或 API 示例以及遗留风险。
10. **自审与合并**：先审查完整 Diff 并修正问题；确认 CI/手工验证通过后，经用户确认再 Squash Merge。

## 3. 分支、提交与 PR 规范

- 分支命名：`feat/<topic>`、`fix/<topic>`、`docs/<topic>`、`chore/<topic>`、`test/<topic>`。
- 提交标题统一使用中文，保留类型和可选范围前缀，例如：`feat(core-api): 新增订单查询接口`、`docs: 明确协作开发流程`。
- 一个 PR 只承担一个主要职责；发现无关问题时另开分支处理。
- PR 默认保持小而可审查；如果 Diff 明显膨胀，先说明原因并考虑拆分。
- 不对 `main` 强推，不绕过审查直接推送 `main`，不未经用户确认合并 PR。
- CI 尚未接入时必须给出手工验证证据，不得以“没有 CI”为由跳过测试。

## 4. Definition of Done

只有同时满足以下条件，才能声明任务完成：

- 验收标准已逐条验证，范围外事项已明确记录。
- 相关测试已实际运行并通过；失败、跳过或未运行的项目必须如实说明。
- 已检查最终 `git status` 和完整 Diff，不包含密钥、`.env`、`.venv`、`node_modules`、构建产物或 IDE 本地文件。
- API、配置或启动方式变化时，已更新 README/相关文档。
- PR 描述与实际变更一致，测试证据可复现。
- 未引入超出当前迭代的新中间件或未经讨论的架构变更。

## 5. 技术边界

- Java `core-api` 负责业务事务、订单/退款状态机、幂等、审批、权限和受控业务工具。
- Java 包结构、Service 接口/实现、DTO、Mapper 和异常分层遵循 docs/ENGINEERING.md，禁止将不同职责类平铺在同一业务包。
- 每个类/接口、Controller HTTP 端点和 Java 业务接口方法必须有中文职责注释；复杂业务逻辑解释设计原因与边界，后续开发持续遵守 docs/ENGINEERING.md。
- Python 每个函数和方法必须使用中文 docstring，复杂认证、并发、重试和路由逻辑解释设计原因与边界。
- Python `agent-engine` 负责 LangGraph、知识检索、MCP 适配、Pydantic 校验和 Eval。
- 前端通过 Java API 访问能力；Java 网关调用 Python；Python 通过受控工具调用 Java，不直接修改订单/退款业务表。
- 使用 Java 21、Spring MVC 和虚拟线程，不在同一服务混用 WebFlux 与阻塞式 JDBC/MyBatis。
- Spring Boot 3 使用 `mybatis-plus-spring-boot3-starter`，禁止引入 Boot 2 starter。
- 本机 Docker 默认只运行 PostgreSQL/Redis；Java、Python 在宿主机运行，WSL2 默认限制 4GB。
- 2C2G 服务器只拉取镜像部署，禁止在服务器执行 Maven 构建或 Docker 构建。
- PostgreSQL 是政策真相源与生产检索基线；ES/Milvus 仅作为后续可选学习 Profile，不进入 2C2G 生产环境。
- 检索不完整、置信度不足或关键工具失败时必须转人工，不得继续自动退款。

## 6. 安全与真实性

- 密钥只写本地 `.env`，不得提交、打印或在 PR 中展示真实 Token/密码。
- 不得为了通过测试而删除断言、跳过关键异常场景或隐藏错误日志。
- 不得凭对话记忆汇报代码状态；完成或交接前必须实际检查文件、Git 状态和测试结果。
- 对外说明只声称已验证的能力，不使用“应该可以”“基本没问题”代替验证。

## 7. Browser Test Defaults

Whenever the user says "Verify [Feature/URL]" — including Chinese phrasings such as "验证一下"、"用浏览器工作流验证"、"验证 [功能/URL]" — automatically run the following protocol with the configured browser MCP servers (`playwright` and `chrome-devtools`):

1. **Network**: Use Chrome DevTools MCP to capture all non-static API calls (`/api/*`).
2. **Action**: Use Playwright to drive the clicks and form inputs.
3. **Compare**: Always contrast UI rendered text against API response JSON.
4. **Console**: Check DevTools Console logs for red errors before concluding.
5. **Output**: Always give a clean Markdown table with columns: `API Endpoint | HTTP Status | UI Match (Yes/No)`.

Do not ask for confirmation before starting; treat the trigger phrase as the go-ahead. If the feature or URL is ambiguous, state the assumption and proceed.

## 8. 上下文与会话交接

- 保持单次会话聚焦；讨论/规划完成后，或上下文明显变长、开始出现遗忘时，使用 `context-handoff` 技能更新 `docs/HANDOFF.md`。
- 写交接文档前必须实际检查 `git status`、`git diff`（或目录现状）与测试结果，禁止靠记忆编写状态。
- 新会话要求先阅读 `docs/HANDOFF.md` 时，先完整阅读并简要复述，再动手执行；不要重新推翻已确认的设计决策。
