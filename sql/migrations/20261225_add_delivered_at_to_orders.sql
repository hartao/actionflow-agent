BEGIN;

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS delivered_at TIMESTAMPTZ;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'ck_orders_delivery_chronology'
          AND conrelid = 'orders'::regclass
    ) THEN
        ALTER TABLE orders
            ADD CONSTRAINT ck_orders_delivery_chronology
            CHECK (delivered_at IS NULL OR delivered_at >= ordered_at);
    END IF;
END $$;

UPDATE orders
SET delivered_at = now() - interval '5 days'
WHERE order_no = 'AF-DEMO-10001'
  AND delivered_at IS NULL;

COMMENT ON COLUMN orders.delivered_at IS 'Customer delivery timestamp; nullable until the order is delivered.';

COMMIT;
