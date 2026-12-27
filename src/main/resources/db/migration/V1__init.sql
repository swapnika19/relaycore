CREATE TABLE receiver (id BIGSERIAL PRIMARY KEY, url TEXT NOT NULL, secret TEXT NOT NULL,
  event_type TEXT NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE event (id BIGSERIAL PRIMARY KEY, type TEXT NOT NULL, payload TEXT NOT NULL,
  idempotency_key TEXT NOT NULL UNIQUE);
CREATE TABLE delivery (id BIGSERIAL PRIMARY KEY, event_id BIGINT NOT NULL REFERENCES event,
  receiver_id BIGINT NOT NULL REFERENCES receiver, status TEXT NOT NULL DEFAULT 'PENDING',
  attempt_count INT NOT NULL DEFAULT 0, next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  lease_until TIMESTAMPTZ, lease_token UUID);
CREATE TABLE delivery_attempt (id BIGSERIAL PRIMARY KEY, delivery_id BIGINT NOT NULL REFERENCES delivery,
  response_code INT, error TEXT, duration_ms BIGINT, created_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE INDEX delivery_due ON delivery (status, next_attempt_at);
