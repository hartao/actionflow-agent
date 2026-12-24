# Transactional Agent roadmap

This roadmap is an implementation plan, not a claim that the listed features
already exist. Each branch is an independent PR with one primary responsibility.
Start each branch from the latest `main`; do not combine later stages to save a
PR. The existing `chore/maven-public-settings` change remains isolated.

## Global acceptance rules

- Run the relevant normal, failure, concurrency and security tests and record
  reproducible evidence in the PR.
- Do not add middleware or a production memory-heavy service. Local Docker
  remains PostgreSQL and Redis only; Java and Python remain on the host.
- Python calls controlled Java APIs for business writes and never writes order
  or refund tables directly.
- API, schema, configuration or startup changes include corresponding docs and
  an upgrade path for an existing local database.
- GitHub Actions, SSE and deployment work remain separate supporting PRs rather
  than additions to the slices below.

## Milestones

### 1. Documentation and deterministic Java foundation

| Branch | Scope and testable acceptance |
| --- | --- |
| `docs/transaction-agent-roadmap` | Record the approved architecture constraints and this roadmap. Documentation only; no implementation claims or business-code changes. |
| `feat/core-api-order-query` | Connect PostgreSQL with the Boot 3 MyBatis-Plus starter and implement order query. Cover found, not found and database failure responses without leaking internals. |
| `feat/core-api-auth-rbac` | Add JWT/RBAC to controlled APIs. Test the role matrix, anonymous access, forbidden access and cross-user authorization boundaries. |
| `feat/core-api-refund-query` | Implement read-only refund progress for the Fast Path. Cover no record, multiple records, ordering and authorization. |
| `feat/core-api-refund-policy` | Add `delivered_at` with seed and existing-database upgrade SQL; implement deterministic delivery-window and amount calculations. Cover exact seven-day boundaries, timezone, missing delivery time, invalid chronology and amount caps. Missing `delivered_at` must not automatically pass a delivery-based rule. |
| `feat/core-api-refund-request` | Add the ID-only refund request API and idempotency. Reject model-supplied amount or eligibility fields; return the same response for an identical retry and a conflict for reuse of `request_id` with a different payload. Java recalculates every business decision. |
| `feat/core-api-approval-workflow` | Implement high-value holds and the approval state machine. Cover one pending ticket per refund where applicable, concurrent decisions, role checks and deterministic expired-refund rejection. Resolve the pre-refund review-ticket boundary explicitly before implementation. |

### 2. Dual-channel execution and retrieval baseline

| Branch | Scope and testable acceptance |
| --- | --- |
| `feat/agent-engine-fast-path` | Route explicit order and refund status queries directly to Java. Tests prove that these calls do not invoke an LLM, enter a ReAct loop or expose write tools; ambiguous input must not be treated as a deterministic write request. |
| `feat/agent-engine-policy-retrieval` | Probe the real OpenAI-compatible embedding dimension first, then align the vector schema and implement PostgreSQL retrieval with keyword/rule fallback. Cover dimension mismatch, Chinese long-form queries, no result and low confidence. Do not guess that a model is 1024-dimensional. |
| `feat/agent-engine-langgraph-readonly` | Add the Agent Path for complex policy questions with read-only tools and checkpoint recovery. Test routing, interruption/resume, prompt injection and low-confidence human handoff. No refund write tool is registered in this slice. |

### 3. Harness before transactional Agent writes

| Branch | Scope and testable acceptance |
| --- | --- |
| `feat/agent-engine-harness-core` | Implement the small `apps/agent-engine/harness/` wrapper with `max_steps`, per-call and total deadlines, allowlists, Pydantic validation and bounded retries. Use fake tools to test cutoff, blocked calls, transient retries and non-retryable failures. Keep the core around 150-200 lines where practical, with tests outside the core. |
| `feat/agent-engine-guarded-refund` | Connect refund request/execution tools through the Harness to Java only. Test authorization denial, limits, repeated failure, low confidence, timeout with unknown outcome and duplicate submission. Verify fail-closed human review, correlated audit records and no duplicate business write. |
| `feat/agent-engine-tool-topk` | Add dynamic tool Top-K as an independent optimization. Measure tool-selection recall and prove that it cannot enlarge the allowlist or remove mandatory authorization, policy or approval steps. |

### 4. Evidence and optional consistency

| Branch | Scope and testable acceptance |
| --- | --- |
| `test/agent-engine-eval-dataset` | Add 50-80 de-identified cases with schema validation for normal small refunds, high-value holds, expired rejection, prompt injection, tool timeout and duplicate submission. Validate fixtures only; report no improvement claims in this PR. |
| `test/agent-engine-ablation-report` | Run the same cases against pure LLM/basic tools and incremental Harness, Fast Path, Top-K and idempotency variants. Record measured safety, success, latency, tokens, retries and duplicate effects in README with unresolved failures. Baseline write tools run only against sandbox/fake adapters; production must not offer a guardrail-disable switch. |
| `feat/core-api-refund-outbox` (optional) | Start only when a real notification or synchronization consumer exists. Test atomic business-state/outbox commit, crash recovery, bounded retries and idempotent repeated delivery. Reuse Java scheduling and PostgreSQL; add no broker or resident service. |

## Schema and implementation gates

1. `orders` currently has `ordered_at` but no `delivered_at`. The policy PR must
   add the business timestamp and representative seeds before implementing a
   "within seven days of delivery" rule.
2. `policy_chunks.embedding` is currently `vector(1536)`. The retrieval PR must
   record the measured model, endpoint configuration name and dimension without
   exposing credentials, then align schema and ingestion. A failed dimension
   check must stop vector insertion clearly.
3. `content_tsvector` currently uses `to_tsvector('simple', ...)`. The baseline
   retrieval PR must test Chinese queries and provide vector plus keyword/rule
   fallback. Elasticsearch BM25 remains an optional local learning profile.
4. `sql/init.sql` runs only for a new PostgreSQL data volume. Every schema change
   needs upgrade SQL or an explicit local rebuild procedure; editing only the
   initialization script is insufficient.
5. `audit_tool_calls.tool_call_id` is unique. A normal attempt starts as one
   `STARTED` row and is updated to its terminal status; blocked attempts are
   recorded without invoking the tool. Retry-attempt identifiers must be defined
   without collapsing distinct attempts into ambiguous audit history.
6. `approval_tickets.refund_id` is currently required. The approval PR must
   define handling for failures before a refund exists: use a valid existing
   refund review flow, or explicitly review a schema change for generic tickets.
   Never create a fictitious refund merely to satisfy the foreign key.
