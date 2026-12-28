BEGIN;

ALTER TABLE approval_tickets
    ALTER COLUMN refund_id DROP NOT NULL;

COMMIT;
