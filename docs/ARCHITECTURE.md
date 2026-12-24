# Architecture decisions

## Approved baseline

- Modular Java monolith: Java 21, Spring MVC and virtual threads.
- Python orchestration: FastAPI, LangGraph and PostgreSQL Checkpointer.
- One PostgreSQL 16 instance for business data, checkpoints and baseline policy retrieval.
- Redis 7 for distributed locks and Lua-based TPM limiting.
- Local Docker runs PostgreSQL and Redis only; Java and Python run on the host.
- The 2C2G server pulls images only. Never build Maven artifacts or Docker images there.

## Retrieval learning track

PostgreSQL remains the policy source of truth and production fallback. Later milestones add optional local profiles:

1. Elasticsearch for Chinese lexical retrieval, BM25, highlighting and reindexing.
2. Milvus for dense vector recall and HNSW tuning.
3. RRF fusion and a common evaluation suite comparing Recall@K, MRR/nDCG, latency and memory.
4. Transactional outbox synchronization with retries, reconciliation and full reindexing.

Elasticsearch and Milvus are derived indexes, not independent sources of policy truth. Incomplete or low-confidence retrieval must lead to human approval rather than an automatic refund.

## Deferred

Nginx, Langfuse Cloud, GitHub Actions, Tencent TCR and cloud deployment are intentionally excluded from the initial skeleton milestone.
