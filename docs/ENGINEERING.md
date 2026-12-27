# Java 工程分层规范

## 1. 分包原则

`core-api` 使用“业务模块＋职责分层”，先按 `order`、`auth` 等业务边界划分，再按类职责分包。不得把实体、DTO、Mapper、Service 和异常全部平铺在同一包中，也不得把业务 Controller 统一堆到网关包。

```text
com.actionflow.core
├── config                       # Spring、Security 等配置
├── common
│   └── web
│       ├── advice               # 全局异常转换
│       └── dto                  # 跨模块通用 Web DTO
├── gateway
│   ├── controller               # 健康检查等网关入口
│   └── dto
│       └── response
└── order
    ├── controller               # 订单 HTTP 接口
    ├── dto
    │   ├── request              # 有请求体或复杂查询参数时使用
    │   └── response
    ├── entity                   # MyBatis 表实体
    ├── exception                # 订单业务异常
    ├── mapper                   # 数据访问接口
    └── service
        ├── OrderQueryService    # 用例接口
        └── impl                 # 用例实现
```

`request` 等空目录不需要提前创建；出现实际类时再增加。`common` 只放确实跨模块复用的类型，不能成为新的杂物包。

## 2. 职责与依赖方向

- Controller 只处理 HTTP 参数、状态码和 DTO，不写业务规则，不直接调用 Mapper。
- Service 接口表达业务用例，`impl` 负责实现；业务规则不得下沉到 Controller 或 Mapper。
- Mapper 只负责数据库访问，不承担业务判断。
- Entity 只表达持久化结构，不直接暴露为 API 请求或响应。
- Request/Response DTO 表达接口契约；通用错误响应放在 `common.web.dto`。
- 业务异常放在所属模块的 `exception` 包，由 `common.web.advice` 统一转换为 HTTP 响应。
- 使用构造器注入，禁止为了省事使用字段注入或静态工具类承载业务流程。

## 3. 命名与实现约束

- 实现类使用 `XxxServiceImpl`，并显式实现对应 `XxxService` 接口和 `@Override`。
- 查询、命令和审批等用例使用能够表达意图的名称，避免 `Manager`、`Helper`、`Util` 等含糊命名。
- 全局异常处理器使用 `GlobalExceptionHandler`；业务异常使用明确含义，如 `OrderNotFoundException`。
- 不为了“企业感”增加空接口、无实现价值的适配层或重复 DTO；分层必须服务于业务边界和可测试性。

## 4. 注释约定

- 每个类和 Java 接口必须有一行中文职责说明，放在类注解之前。
- 每个 Controller HTTP 端点和 Java 业务接口方法必须有中文注释，说明用途、关键输入或异常边界。
- 难懂的业务分支必须解释“为什么这样处理”以及安全、事务、幂等或状态边界，不写逐行翻译式注释。
- 简单 getter/setter、显而易见的 DTO 字段和清晰测试方法不强制逐行注释，避免注释噪声。
- Python 每个函数和方法（包括私有方法、异步方法及测试夹具）必须使用中文 docstring 说明职责；复杂认证、并发、重试和路由逻辑需解释边界。
- 修改逻辑时同步更新注释；注释必须与当前实现一致，不得保留过期设计说明。

## 5. 测试与变更纪律

- 测试目录镜像主代码包结构，HTTP 集成测试放在对应 `controller` 包。
- 包移动必须同步更新包声明、导入和测试，运行完整测试证明行为未变。
- 纯结构重构不得顺带修改 API 路径、响应字段、数据库结构或业务规则。
- 新业务模块沿用同样结构；跨模块共享前先确认真实复用关系，避免过早抽象。
