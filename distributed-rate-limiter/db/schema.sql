-- Schema for the Distributed Rate-Limiter & API Gateway Middleware.
-- Executed automatically by the PostgreSQL container on first start.

CREATE TABLE IF NOT EXISTS api_clients (
    id                      BIGSERIAL        PRIMARY KEY,
    api_key                 VARCHAR(64)      NOT NULL UNIQUE,
    client_name             VARCHAR(100)     NOT NULL,
    tier                    VARCHAR(20)      NOT NULL,
    bucket_capacity         INTEGER          NOT NULL CHECK (bucket_capacity > 0),
    refill_rate_per_second  DOUBLE PRECISION NOT NULL CHECK (refill_rate_per_second > 0),
    active                  BOOLEAN          NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ      NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS request_audit_logs (
    id                BIGSERIAL    PRIMARY KEY,
    api_key           VARCHAR(64),
    client_name       VARCHAR(100),
    tier              VARCHAR(20),
    http_method       VARCHAR(10)  NOT NULL,
    endpoint          VARCHAR(255) NOT NULL,
    status_code       INTEGER      NOT NULL,
    allowed           BOOLEAN      NOT NULL,
    remaining_tokens  INTEGER,
    client_ip         VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_api_key_created ON request_audit_logs (api_key, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_created         ON request_audit_logs (created_at);
CREATE INDEX IF NOT EXISTS idx_audit_status          ON request_audit_logs (status_code);

-- Sample clients -------------------------------------------------------------
-- FREE: burst of 5 requests, refills 1 token every 2 seconds
-- PRO : burst of 100 requests, refills 20 tokens per second
-- REVOKED: deactivated key, used to demonstrate HTTP 403
INSERT INTO api_clients (api_key, client_name, tier, bucket_capacity, refill_rate_per_second, active) VALUES
    ('free-demo-key-123',    'Acme Free Corp',   'FREE', 5,   0.5,  TRUE),
    ('pro-demo-key-456',     'Globex Pro Inc',   'PRO',  100, 20.0, TRUE),
    ('revoked-demo-key-000', 'Initech Revoked',  'FREE', 5,   0.5,  FALSE)
ON CONFLICT (api_key) DO NOTHING;
