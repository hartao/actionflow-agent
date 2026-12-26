DROP TABLE IF EXISTS refund_records CASCADE;
DROP TABLE IF EXISTS refund_idempotency_log;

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
