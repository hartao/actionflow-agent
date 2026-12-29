-- ActionFlow-Agent local development baseline.
-- Runs only when PostgreSQL initializes a new data volume.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE sys_user (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    role VARCHAR(32) NOT NULL,
    status SMALLINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_sys_user_role CHECK (role IN ('ADMIN', 'APPROVER', 'VIEWER')),
    CONSTRAINT ck_sys_user_status CHECK (status IN (0, 1))
);

CREATE TABLE orders (
    id BIGSERIAL PRIMARY KEY,
    order_no VARCHAR(64) NOT NULL UNIQUE,
    customer_ref VARCHAR(100) NOT NULL,
    item_summary VARCHAR(500) NOT NULL,
    total_amount NUMERIC(14, 2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    status VARCHAR(32) NOT NULL,
    ordered_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ,
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_orders_total_amount CHECK (total_amount >= 0),
    CONSTRAINT ck_orders_delivery_chronology CHECK (delivered_at IS NULL OR delivered_at >= ordered_at),
    CONSTRAINT ck_orders_status CHECK (status IN ('PAID', 'SHIPPED', 'COMPLETED', 'CANCELLED'))
);

CREATE TABLE refund_idempotency_log (
    id BIGSERIAL PRIMARY KEY,
    request_id VARCHAR(128) NOT NULL UNIQUE,
    order_id BIGINT NOT NULL REFERENCES orders (id),
    request_hash CHAR(64) NOT NULL,
    response_snapshot JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ
);

CREATE TABLE refund_records (
    id BIGSERIAL PRIMARY KEY,
    refund_no VARCHAR(64) NOT NULL UNIQUE,
    order_id BIGINT NOT NULL REFERENCES orders (id),
    request_id VARCHAR(128) NOT NULL UNIQUE REFERENCES refund_idempotency_log (request_id),
    amount NUMERIC(14, 2) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(32) NOT NULL,
    thread_id VARCHAR(128),
    decision_source VARCHAR(32),
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_refund_records_amount CHECK (amount > 0),
    CONSTRAINT ck_refund_records_status CHECK (status IN (
        'EVALUATING', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED',
        'EXECUTING', 'SUCCEEDED', 'FAILED', 'CANCELLED'
    )),
    CONSTRAINT ck_refund_records_decision_source CHECK (
        decision_source IS NULL OR decision_source IN ('AI', 'AUTO', 'HUMAN', 'SYSTEM')
    )
);

CREATE TABLE approval_tickets (
    id BIGSERIAL PRIMARY KEY,
    ticket_no VARCHAR(64) NOT NULL UNIQUE,
    refund_id BIGINT REFERENCES refund_records (id),
    thread_id VARCHAR(128),
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    proposed_payload JSONB NOT NULL,
    final_payload JSONB,
    decision VARCHAR(16),
    decision_reason VARCHAR(1000),
    approver_id BIGINT REFERENCES sys_user (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at TIMESTAMPTZ,
    CONSTRAINT ck_approval_tickets_status CHECK (
        status IN ('PENDING', 'APPROVED', 'REJECTED', 'MODIFIED', 'CANCELLED')
    ),
    CONSTRAINT ck_approval_tickets_decision CHECK (
        decision IS NULL OR decision IN ('APPROVE', 'REJECT', 'MODIFY')
    )
);
CREATE UNIQUE INDEX uk_approval_tickets_pending_refund
    ON approval_tickets (refund_id) WHERE status = 'PENDING';

CREATE TABLE policy_chunks (
    id BIGSERIAL PRIMARY KEY,
    policy_code VARCHAR(100) NOT NULL,
    policy_version VARCHAR(32) NOT NULL,
    title VARCHAR(300) NOT NULL,
    content TEXT NOT NULL,
    content_tsvector TSVECTOR GENERATED ALWAYS AS (
        to_tsvector('simple', coalesce(title, '') || ' ' || coalesce(content, ''))
    ) STORED,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    embedding vector(1024),
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_policy_chunks_version UNIQUE (policy_code, policy_version, title),
    CONSTRAINT ck_policy_chunks_effective_range CHECK (
        effective_to IS NULL OR effective_to > effective_from
    )
);
CREATE INDEX idx_policy_chunks_fts ON policy_chunks USING gin (content_tsvector);
CREATE INDEX idx_policy_chunks_embedding_hnsw
    ON policy_chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_policy_chunks_effective ON policy_chunks (effective_from, effective_to);

CREATE TABLE audit_tool_calls (
    id BIGSERIAL PRIMARY KEY,
    trace_id VARCHAR(128) NOT NULL,
    thread_id VARCHAR(128),
    tool_call_id VARCHAR(128) NOT NULL UNIQUE,
    tool_name VARCHAR(128) NOT NULL,
    request_payload JSONB NOT NULL,
    response_payload JSONB,
    status VARCHAR(32) NOT NULL,
    error_message TEXT,
    latency_ms INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_audit_tool_calls_status CHECK (
        status IN ('STARTED', 'SUCCEEDED', 'FAILED', 'BLOCKED')
    ),
    CONSTRAINT ck_audit_tool_calls_latency CHECK (latency_ms IS NULL OR latency_ms >= 0)
);
CREATE INDEX idx_audit_tool_calls_trace ON audit_tool_calls (trace_id, created_at);
CREATE INDEX idx_refund_records_order ON refund_records (order_id, created_at);
CREATE INDEX idx_refund_idempotency_order ON refund_idempotency_log (order_id, created_at);

CREATE TABLE outbox_events (
    id BIGSERIAL PRIMARY KEY,
    dedupe_key VARCHAR(160) NOT NULL UNIQUE,
    event_type VARCHAR(64) NOT NULL,
    aggregate_type VARCHAR(32) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'NEW',
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    delivered_at TIMESTAMPTZ,
    last_error TEXT,
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('NEW', 'DELIVERED', 'FAILED')),
    CONSTRAINT ck_outbox_events_attempts CHECK (attempts >= 0)
);
CREATE INDEX idx_outbox_events_delivery ON outbox_events (status, next_attempt_at, id);
CREATE INDEX idx_outbox_events_aggregate ON outbox_events (aggregate_type, aggregate_id);

CREATE TABLE notification_deliveries (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL UNIQUE REFERENCES outbox_events (id),
    channel VARCHAR(32) NOT NULL,
    recipient VARCHAR(128) NOT NULL,
    title VARCHAR(300) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_notification_deliveries_created ON notification_deliveries (created_at);
-- Demo rows contain no active login credential and no customer/company data.
INSERT INTO sys_user (username, password_hash, display_name, role, status)
VALUES ('demo_approver', 'DISABLED_CHANGE_ME', 'Demo Approver', 'APPROVER', 0)
ON CONFLICT (username) DO NOTHING;

INSERT INTO orders (order_no, customer_ref, item_summary, total_amount, status, ordered_at, delivered_at)
VALUES ('AF-DEMO-10001', 'demo-customer', 'Demo mechanical keyboard', 199.00, 'COMPLETED', now() - interval '10 days', now() - interval '5 days')
ON CONFLICT (order_no) DO NOTHING;

INSERT INTO policy_chunks (policy_code, policy_version, title, content, metadata, effective_from)
VALUES
    ('REFUND-DEMO', '1.0', '七天无理由退货',
     '演示政策：已完成的订单在满足商品完好等条件时，可在签收后七天内申请七天无理由退货。',
     '{"category":"refund","demo":true}'::jsonb, '2026-01-01T00:00:00Z'),
    ('REFUND-DEMO', '1.0', '高风险退款人工复核',
     '演示政策：异常频次、金额超限或政策检索置信度不足时，必须创建人工审批工单，不得自动执行退款。',
     '{"category":"risk","demo":true}'::jsonb, '2026-01-01T00:00:00Z')
ON CONFLICT (policy_code, policy_version, title) DO NOTHING;

-- LangGraph Checkpointer creates its own checkpoint tables when configured.
