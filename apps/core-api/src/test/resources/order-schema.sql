DROP TABLE IF EXISTS orders CASCADE;

CREATE TABLE orders (
    id BIGSERIAL PRIMARY KEY,
    order_no VARCHAR(64) NOT NULL UNIQUE,
    customer_ref VARCHAR(100) NOT NULL,
    item_summary VARCHAR(500) NOT NULL,
    total_amount NUMERIC(14, 2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    status VARCHAR(32) NOT NULL,
    ordered_at TIMESTAMPTZ NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO orders (order_no, customer_ref, item_summary, total_amount, currency, status, ordered_at)
VALUES ('AF-DEMO-10001', 'demo-customer', 'Demo mechanical keyboard', 199.00, 'CNY', 'COMPLETED', '2026-01-02T03:04:05Z');
