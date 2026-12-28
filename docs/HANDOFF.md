# Session Handoff

- **更新时间**: 2026-12-27 15:05
- **当前目标**: 基于实测 BGE-M3 1024 维 embedding，建立 PostgreSQL/pgvector 政策向量检索与中文关键词兜底，低置信度 fail closed 转人工。
- **来源锚点**: 当前分支 `feat/agent-engine-policy-retrieval`；基点/远程 main `7ca3ee4af609cfb06a252c8b3d2a7d31ba6ee7e7`；开发目录 `D:\ActionFlow-Agent`。

## 1. 当前精确状态（Verified State）

- **文件/Git 状态**:
  - 当前分支由 AI 从包含 Fast Path PR #12 的最新 main 创建；所有修改尚未提交、尚未推送。
  - 新增 `rag/openai_probe.py`、`embeddings.py`、`models.py`、`schemas.py`、`errors.py`、`repository.py`、`service.py`、`embed_policies.py` 及相关测试。
  - `Settings` 新增 OpenAI、PostgreSQL DSN、1024 维与检索阈值配置；`main.py` 增加延迟创建的 `POST /api/retrieval/query` 和资源释放。
  - `pyproject.toml`/`uv.lock` 新增 asyncpg 0.32.0；`sql/init.sql` 与迁移脚本将 embedding 调整为 1024。
  - 更新 `.env.example`、README、迁移 README 和本交接文件；未修改 Java 业务代码或新增中间件。
- **真实模型探测**:
  - `python -m agent_engine.rag.openai_probe` 实测：chat_ok=true、tool_calling_ok=true、embedding_dimension=1024、embedding_model=BGE-M3。
  - 探测脚本只输出布尔状态和维度，不输出 Key、Token、完整响应或中转站地址。
- **检索与降级边界**:
  - `POST /api/retrieval/query` 接受 query/topK，向量相似度默认阈值为 0.65。
  - 向量达到阈值返回 `OK/VECTOR`；embedding 网络故障或向量低分尝试参数化中文 ILIKE 关键词匹配，返回 `OK/KEYWORD_FALLBACK`。
  - 不依赖 `content_tsvector('simple')` 做中文长句兜底；当前只使用演示 `REFUND-DEMO` 政策编码规则。
  - 无政策匹配或无可靠结果返回 `REVIEW_REQUIRED/NONE`，不返回片段，不进入自动退款。
  - embedding 维度不一致单独报 `EMBEDDING_DIMENSION_MISMATCH`，不被关键词结果掩盖。
  - asyncpg 连接池 min=1/max=5，按需初始化并用 asyncio.Lock 防止并发重复创建。
- **数据库与真实数据**:
  - 本地迁移前确认非空向量数为 0，迁移后 `policy_chunks.embedding` 为 `vector(1024)`。
  - `python -m agent_engine.rag.embed_policies` 使用真实 BGE-M3 为 2 条演示政策写入向量；数据库 `vector_dims` 均为 1024。
  - 完整 `init.sql` 已在临时空库验证为 `vector(1024)`；迁移在空向量场景执行成功；临时数据库已删除。
  - 迁移遇到已有非空向量会失败，不静默删除数据；本地两条真实演示向量保留供后续测试。
- **已验证结果**:
  - `.\.venv\Scripts\python.exe -m pytest -q`：20 passed、0 failed、0 skipped，含 1 条既有 TestClientDeprecationWarning。
  - 测试覆盖向量通过、向量低分兜底、embedding 故障兜底、无匹配/低置信度、维度错误不掩盖、API 映射、维度校验和 pgvector 文本格式。
  - 真实 API：`签收后七天可以退货吗` 返回 OK/VECTOR/0.764436，命中七天政策；`大额退款需要人工复核吗` 返回 OK/VECTOR/0.752987，命中高风险复核政策。
  - 模拟 embedding 地址不可用后，`七天无理由退货` 返回 OK/KEYWORD_FALLBACK/0.99；`refund` 返回 REVIEW_REQUIRED/LOW_CONFIDENCE；天气问题返回 NO_POLICY_MATCH。
  - FastAPI 已停止，8000 无监听；PostgreSQL/Redis 继续运行。
- **明确未做**:
  - 无 LangGraph、ReAct、RAG 重排、RRF、多政策编码路由、ES/Milvus 生产部署或自动退款。

## 2. 关键决策与原因（Decisions & Why）

- **先实测再改维度**: 真实 BGE-M3 为 1024，未按常见 1536 或其他国产模型猜测。
- **向量优先＋规则兜底**: 保留 pgvector 语义召回，同时避免 `simple` 分词导致中文检索失效。
- **区分故障类型**: 网络故障允许降级，维度配置错误必须清晰失败，避免错误数据悄悄入库。
- **迁移保护已有向量**: 非空向量必须先备份重嵌，不允许为了改表而删除政策证据。
- **连接池延迟初始化**: Fast Path 测试不依赖 PostgreSQL，生产连接数保持小且有界。

## 3. 已排除的死胡同（Dead Ends - 切勿重试）

- ❌ 未探测就保留 vector(1536) 或猜成 1024 —— 本次先用真实 BGE-M3 探测，再迁移。
- ❌ 维度错误时静默使用关键词成功结果 —— 配置问题必须暴露，当前单独异常和 503。
- ❌ 把已有向量直接 ALTER TYPE 而不检查 —— 迁移在存在向量时失败，要求重新生成。
- ❌ 用 `simple` 全文检索作为中文唯一兜底 —— 当前使用参数化 ILIKE 和确定性评分。
- ❌ 低置信度继续给政策片段并自动退款 —— 当前返回 REVIEW_REQUIRED 和空 chunks。

## 4. 精确锚点与下一步（Next Immediate Steps）

- **核心相关文件**:
  - `apps/agent-engine/agent_engine/rag/openai_probe.py`（真实 chat/tool/embedding 探测）
  - `apps/agent-engine/agent_engine/rag/embeddings.py`（异步 embedding 与维度校验）
  - `apps/agent-engine/agent_engine/rag/repository.py`（pgvector/关键词 SQL 与连接池）
  - `apps/agent-engine/agent_engine/rag/service.py`（向量优先、关键词兜底和降级）
  - `apps/agent-engine/agent_engine/rag/embed_policies.py`（缺失向量入库）
  - `sql/migrations/20261227_align_policy_embedding_dimension.sql`
- **下一步动作（按顺序）**:
  1. 用户检查最终 `git status`、完整 Diff 和暂存内容，确认无 `.env`、`.venv`、Key、Token、临时数据库或缓存。
  2. 用户提交，建议 `feat(agent-engine): 新增 PostgreSQL 政策检索`，再推送并创建 PR。
  3. PR 记录真实 BGE-M3 1024 探测、20 passed、迁移/初始化和 VECTOR/KEYWORD_FALLBACK/REVIEW_REQUIRED 实测证据；用户自审并合并。
  4. 合并后进入 `feat/agent-engine-langgraph-readonly`：只读 Agent Path、检查点恢复、Prompt 注入与低置信度转人工，不注册退款写工具。
