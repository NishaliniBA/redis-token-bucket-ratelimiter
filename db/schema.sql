CREATE TABLE api_clients (
    api_key VARCHAR(64) PRIMARY KEY,
    client_name VARCHAR(100) NOT NULL,
    tier VARCHAR(20) NOT NULL,          -- 'FREE' or 'PRO'
    bucket_capacity INT NOT NULL,       -- Max burst tokens
    refill_rate_per_sec INT NOT NULL,   -- Tokens added per second
    is_active BOOLEAN DEFAULT TRUE
);

CREATE TABLE request_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    api_key VARCHAR(64) REFERENCES api_clients(api_key),
    endpoint VARCHAR(255) NOT NULL,
    http_status INT NOT NULL,           -- 200 or 429
    remaining_tokens INT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Seed sample API keys
INSERT INTO api_clients (api_key, client_name, tier, bucket_capacity, refill_rate_per_sec)
VALUES 
    ('key-free-123', 'Basic Student App', 'FREE', 5, 1),
    ('key-pro-999', 'Enterprise Partner', 'PRO', 50, 10);