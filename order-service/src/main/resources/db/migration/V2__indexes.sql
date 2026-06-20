-- V2: Supporting indexes for the expiry sweep and payment lookups

CREATE INDEX idx_orders_status_expiry ON orders (status, reservation_expires_at);
CREATE INDEX idx_payments_order_id ON payments (order_id);
CREATE INDEX idx_idempotency_lookup ON idempotency_records (idempotency_key, request_type);
