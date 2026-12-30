DROP TABLE IF EXISTS notification_deliveries;
DROP TABLE IF EXISTS outbox_events CASCADE;
DROP TABLE IF EXISTS audit_tool_calls;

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