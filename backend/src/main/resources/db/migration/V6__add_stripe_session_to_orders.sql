ALTER TABLE orders ADD COLUMN stripe_session_id VARCHAR(255);
ALTER TABLE orders ADD CONSTRAINT uk_orders_stripe_session UNIQUE (stripe_session_id);