# Session Handoff

- **更新时间**: 2026-12-25 16:40
- **当前目标**: 为 `core-api` 增加基于 `sys_user`、BCrypt 和短期 JWT 的登录与 RBAC，保护现有订单查询并保持健康检查公开。
- **来源锚点**: 当前分支 `feat/core-api-auth-rbac`；基点/远程 main `6f4db5978e9dc361ac45c25ee170db43b277fe84`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前认证分支由 AI 从包含包结构重构 PR #6 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `auth/controller`、`auth/dto/request`、`auth/dto/response`、`auth/service`、`auth/service/impl`，以及 `user/entity`、`user/mapper`。
  - 新增 `config/JwtProperties`、`JwtConfig`、`SecurityConfig`、`DevAdminInitializer` 和 `common/security/SecurityErrorHandler`，遵循 `docs/ENGINEERING.md` 分层。
  - 27 个主代码类和 4 个测试类均有一行中文职责注释；HTTP 端点、Java 业务接口方法及复杂安全分支已补充中文说明，并固化为后续工程规范。
  - 修改 `.env.example`、`README.md`、`pom.xml`、`application.yml`、全局异常处理和三个既有测试；新增 `AuthIntegrationTest` 与 `auth-schema.sql`。
  - 本地 `.env` 已写入随机 JWT 密钥和开发管理员密码，仍被 `.gitignore` 忽略；未打印、未提交凭据。
- **接口与安全边界**:
  - `POST /api/auth/login` 公开，校验数据库用户、BCrypt 密码和启用状态，返回 HS256 Bearer JWT，默认有效期 900 秒。
  - `GET /api/auth/me` 返回当前认证用户及角色。
  - `/health` 公开；`/api/orders/**` 要求 `ADMIN`、`APPROVER` 或 `VIEWER` 任一角色。
  - 无令牌、篡改或过期令牌返回 401 `UNAUTHORIZED`；角色不足返回 403 `ACCESS_DENIED`。
  - 错误密码、未知/禁用用户不泄露内部身份细节；登录校验增加 BCrypt 72 UTF-8 字节边界。
  - JWT_SECRET 至少 32 UTF-8 字节且示例留空；缺失或过短会在启动时失败，不提供默认生产密钥。
  - 本地管理员只在 `dev` Profile 且同时配置用户名/密码时初始化；密码以 BCrypt 写入 `sys_user`，不新增公开注册接口。
- **已验证结果**:
  - `.\mvnw.cmd --no-transfer-progress clean test`：BUILD SUCCESS；Tests run 14、Failures 0、Errors 0、Skipped 0。
  - `AuthIntegrationTest` 10 个：公开健康检查、三种角色、当前用户、无令牌、未知角色、错误/禁用登录、篡改/过期令牌、参数校验、超长密码。
  - 既有健康检查、数据库异常脱敏和真实 PostgreSQL 订单查询共 4 个测试均通过，订单测试已改为携带有效 JWT。
  - 本地 `dev` Profile 实测：`local_admin` 初始化成功；登录 200、me 200、携带 JWT 查询订单 200、匿名查询 401。
  - 密码和 Token 未写入验证输出；手动 Java 服务已停止，PostgreSQL/Redis 继续运行。
- **明确未做**:
  - 无刷新令牌、主动撤销、登录限流、跨用户订单归属校验、用户管理或审批接口。
  - 禁用用户后，已签发令牌在剩余有效期内仍可使用；README 已明确该限制，不得宣称完整生产认证体系。

## 2. 关键决策与原因（Decisions & Why）

- **Spring Security Resource Server**: 复用成熟 JWT 校验和 Security 过滤器链，没有引入新中间件或自写签名算法。
- **单服务 HS256**: 当前只有 Java 签发和校验，使用环境变量对称密钥即可；不提前引入密钥服务。
- **短期无状态令牌**: 默认 15 分钟降低被盗令牌影响，同时明确记录撤销和角色变化滞后限制。
- **数据库用户真相源**: 登录使用现有 `sys_user`，不建立另一套内存用户体系；开发初始化仅限 `dev`。
- **统一错误契约**: Security 入口点/拒绝处理器与全局 Advice 分离，避免把过滤器异常和 Controller 异常混在一起。
- **小垂直切片**: 只保护已有订单 API，退款查询仍是下一独立 PR。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 提交固定 JWT 密钥或可用管理员密码 —— 示例密钥已留空，本地随机凭据只在被忽略的 `.env`。
- ❌ 通过公开注册接口创建首个管理员 —— 本轮不需要且会扩大攻击面；使用受限的 dev 初始化。
- ❌ 自写 JWT 签名/解析或关闭 SSL 校验 —— 使用 Spring Security/Nimbus，任何网络问题都不得通过关闭安全校验解决。
- ❌ 把实体、登录 DTO、Service 和 Security 配置平铺到同一包 —— 已按工程规范拆分。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/core-api/src/main/java/com/actionflow/core/config/SecurityConfig.java`（公开路径、订单角色矩阵、无状态会话）
  - `apps/core-api/src/main/java/com/actionflow/core/config/JwtConfig.java`（HS256、issuer/expiry 校验、角色转换）
  - `apps/core-api/src/main/java/com/actionflow/core/auth/service/impl/AuthServiceImpl.java`（登录、BCrypt、禁用用户）
  - `apps/core-api/src/main/java/com/actionflow/core/config/DevAdminInitializer.java`（仅 dev 的管理员初始化）
  - `apps/core-api/src/test/java/com/actionflow/core/auth/controller/AuthIntegrationTest.java`（安全集成测试）
  - `README.md`（本地登录、订单调用与限制说明）
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认不包含 `.env`、Token、真实密码或 `target/`。
  2. 用户提交，建议 `feat(core-api): 新增 JWT 登录与角色鉴权`，再推送并创建 PR。
  3. PR 记录 14 个测试及手动登录/me/order 200、匿名 401 的证据，同时列出刷新、撤销、限流等非目标；用户自审并合并。
  4. 合并后从最新 main 创建 `feat/core-api-refund-query`，不得把退款或 Harness 混入当前认证 PR。
