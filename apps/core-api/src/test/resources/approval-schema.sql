DROP TABLE IF EXISTS approval_tickets;

CREATE TABLE approval_tickets (
    id BIGSERIAL PRIMARY KEY,
    ticket_no VARCHAR(64) NOT NULL UNIQUE,
    refund_id BIGINT NOT NULL REFERENCES refund_records (id),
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
