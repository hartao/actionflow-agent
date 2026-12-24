# Architecture decisions

## Approved baseline

- Modular Java monolith: Java 21, Spring MVC and virtual threads.
- Python orchestration: FastAPI, LangGraph and PostgreSQL Checkpointer.
- One PostgreSQL 16 instance for business data, checkpoints and baseline policy retrieval.
- Redis 7 for distributed locks and Lua-based TPM limiting.
- Local Docker runs PostgreSQL and Redis only; Java and Python run on the host.
- The 2C2G server pulls images only. Never build Maven artifacts or Docker images there.

## Transactional Agent guardrails

- Use two execution paths. Deterministic read-only requests such as order and
  refund status queries use a Fast Path directly to Java APIs. Only policy
  judgment, compound disputes and high-risk workflows enter the LangGraph Agent
  Path. Neither path may bypass Java authorization or business rules.
- Java is the sole authority for refund eligibility, refundable amounts, limits,
  deadlines and state transitions. Agent tools accept business identifiers and
  enums such as `order_no`, `reason_code` and `request_id`; model-supplied
  amounts or eligibility conclusions are not trusted input.
- The Python Agent Harness is a small execution wrapper, not a new framework.
  It enforces maximum steps, per-call and total deadlines, tool allowlists,
  Pydantic input validation and bounded retries before any transactional write
  tool is enabled.
- Retry only transient failures of idempotent operations. Never automatically
  retry validation, authorization or business rejections, and never blindly
  repeat a write whose outcome is unknown after a timeout.
- Record every attempted tool call in `audit_tool_calls` with trace and call
  identifiers, terminal or blocked status, and latency where available. A
  blocked call must not reach the underlying tool.
- Authorization failures, limit violations, repeated failures and low
  confidence must fail closed and enter the human-review flow. They must never
  silently fall through to an automatic refund.
- Evaluate changes with the same de-identified dataset and explicit ablations.
  Report measured safety, task success, latency, token use and duplicate-write
  behavior together with unresolved failures. Do not claim unmeasured gains.

## Retrieval learning track

PostgreSQL remains the policy source of truth and production fallback. Later milestones add optional local profiles:

1. Elasticsearch for Chinese lexical retrieval, BM25, highlighting and reindexing.
2. Milvus for dense vector recall and HNSW tuning.
3. RRF fusion and a common evaluation suite comparing Recall@K, MRR/nDCG, latency and memory.

Elasticsearch and Milvus are derived indexes, not independent sources of policy truth.
Incomplete or low-confidence retrieval must lead to human approval rather than an automatic refund.
The PostgreSQL baseline must not rely on `simple` text search as its only
Chinese retrieval strategy. Use vector retrieval together with keyword or rule
fallbacks, and validate the actual embedding model dimension before writing
vectors or fixing the schema dimension.

## Optional transactional outbox

A PostgreSQL outbox is deferred until a concrete notification or synchronization
consumer exists. If enabled, one design may serve refund notifications and
derived-index synchronization; do not create separate mechanisms for each.

- Commit the business state change and its outbox event in one local transaction.
- Reuse the Java process for bounded scheduled polling; do not add a message
  broker or another production service.
- Make delivery idempotent and provide retries, reconciliation and retention.
- Treat outbox support as an optional milestone, not part of the initial 2C2G
  production baseline.

## Deferred

Nginx, Langfuse Cloud, GitHub Actions, Tencent TCR and cloud deployment are intentionally excluded from the initial skeleton milestone.
