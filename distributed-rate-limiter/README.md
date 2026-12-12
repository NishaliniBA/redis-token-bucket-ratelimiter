# Distributed Rate-Limiter & API Gateway Middleware

A Spring Boot 3 (Java 17) gateway middleware that protects HTTP APIs with a **distributed Token Bucket rate limiter**.

* **Redis 7** holds the bucket state; refill + consume is executed as a single **atomic Lua script**, so any number of app instances share one consistent limit.
* **PostgreSQL 16** stores API clients (tier, bucket capacity, refill rate, active flag) and an **asynchronous audit trail** of every request.
* **Fail-open**: if Redis is down or misbehaves, requests are allowed (and the incident is logged) instead of taking the API down.

## Architecture

```mermaid
flowchart LR
    C[Client] -->|"GET /api/v1/data + X-API-KEY"| F[RateLimitFilter]
    F -->|1. lookup API key, cached 30s| PG[(PostgreSQL<br/>api_clients)]
    F -->|2. EVAL token_bucket.lua| R[(Redis<br/>token buckets)]
    F -->|200 forward| API[DemoApiController]
    F -.->|401 / 403 / 429| C
    F -.->|"3. @Async audit"| A[AuditLogService]
    A --> PG2[(PostgreSQL<br/>request_audit_logs)]
```

### Request decision flow

| Condition                                  | Response | Notes                                                        |
|--------------------------------------------|----------|--------------------------------------------------------------|
| `X-API-KEY` header missing or unknown      | `401`    | JSON error body                                              |
| Key known, client `active = false`         | `403`    | JSON error body                                              |
| Token bucket empty                         | `429`    | `Retry-After`, `X-RateLimit-Limit`, `X-RateLimit-Remaining: 0` |
| Token available                            | `200`    | `X-RateLimit-Limit`, `X-RateLimit-Remaining`                 |
| Redis unavailable                          | `200`    | Fail-open; `X-RateLimit-Remaining` omitted                   |

Every outcome (including 401/403/429) is written to `request_audit_logs` asynchronously.

### Token bucket (`scripts/token_bucket.lua`)

1. `HMGET` the `tokens` and `last_refill` fields (a new key starts with a full bucket).
2. Refill: `tokens = min(bucket_capacity, tokens + elapsed_seconds * refill_rate)`.
3. If `tokens >= 1`, consume one token and allow; otherwise deny.
4. `HMSET` the new state and `EXPIRE` the key (time to fully refill + 60 s).
5. Return `{allowed, remaining_tokens}`.

Time comes from the Redis server clock (`TIME`), so application-node clock skew is irrelevant.

## Project layout

```
distributed-rate-limiter/
├── pom.xml
├── docker-compose.yml
├── db/schema.sql
├── README.md
└── src
    ├── main
    │   ├── java/com/gateway/ratelimiter/
    │   │   ├── RateLimiterApplication.java
    │   │   ├── controller/DemoApiController.java
    │   │   ├── filter/RateLimitFilter.java
    │   │   ├── model/{ApiClient,RequestLog}.java
    │   │   ├── repository/{ApiClientRepository,RequestLogRepository}.java
    │   │   └── service/{RateLimiterService,AuditLogService}.java
    │   └── resources/
    │       ├── application.yml
    │       └── scripts/token_bucket.lua
    └── test/java/com/gateway/ratelimiter/RateLimiterServiceTest.java
```

## Prerequisites

* JDK 17+
* Maven 3.9+
* Docker with Docker Compose v2

## Setup

```bash
# 1. Start PostgreSQL 16 (schema + sample keys auto-loaded) and Redis 7
docker compose up -d

# 2. Run the unit tests
mvn test

# 3. Start the application on http://localhost:8080
mvn spring-boot:run
```

> `db/schema.sql` only runs the first time the Postgres volume is created. To reset the database:
> `docker compose down -v && docker compose up -d`.

Connection settings can be overridden with environment variables:
`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`.

### Sample API keys

| API key                | Client          | Tier   | Capacity | Refill       | Active |
|------------------------|-----------------|--------|----------|--------------|--------|
| `free-demo-key-123`    | Acme Free Corp  | `FREE` | 5        | 0.5 tokens/s | yes    |
| `pro-demo-key-456`     | Globex Pro Inc  | `PRO`  | 100      | 20 tokens/s  | yes    |
| `revoked-demo-key-000` | Initech Revoked | `FREE` | 5        | 0.5 tokens/s | **no** |

## Try it with curl

**200 OK** – first request with a valid key:

```bash
curl -i -H "X-API-KEY: free-demo-key-123" http://localhost:8080/api/v1/data
```

```
HTTP/1.1 200
X-RateLimit-Limit: 5
X-RateLimit-Remaining: 4
Content-Type: application/json

{"message":"Protected data served successfully","client":"Acme Free Corp","tier":"FREE","timestamp":"..."}
```

**429 Too Many Requests** – burst past the FREE bucket (capacity 5):

```bash
for i in $(seq 1 8); do
  curl -s -o /dev/null -w "request $i -> HTTP %{http_code}\n" \
       -H "X-API-KEY: free-demo-key-123" http://localhost:8080/api/v1/data
done
```

```
request 1 -> HTTP 200
...
request 5 -> HTTP 200
request 6 -> HTTP 429
request 7 -> HTTP 429
request 8 -> HTTP 429
```

```bash
curl -i -H "X-API-KEY: free-demo-key-123" http://localhost:8080/api/v1/data
```

```
HTTP/1.1 429
X-RateLimit-Limit: 5
X-RateLimit-Remaining: 0
Retry-After: 2
Content-Type: application/json

{"status":429,"error":"Too Many Requests","message":"Rate limit exceeded for tier FREE. Retry after 2 second(s)"}
```

**PRO tier** has a much larger bucket:

```bash
for i in $(seq 1 30); do
  curl -s -o /dev/null -w "%{http_code} " -H "X-API-KEY: pro-demo-key-456" http://localhost:8080/api/v1/data
done; echo
```

**401 Unauthorized** (missing / unknown key) and **403 Forbidden** (deactivated key):

```bash
curl -i http://localhost:8080/api/v1/data
curl -i -H "X-API-KEY: does-not-exist" http://localhost:8080/api/v1/data
curl -i -H "X-API-KEY: revoked-demo-key-000" http://localhost:8080/api/v1/data
```

### Inspect the bucket in Redis

```bash
docker exec -it ratelimiter-redis redis-cli HGETALL rate_limit:free-demo-key-123
```

### Connect to PostgreSQL

```bash
docker exec -it ratelimiter-postgres psql -U ratelimiter -d ratelimiter
```

## SQL analytics queries

```sql
-- 1. Requests per client and outcome (last 24 hours)
SELECT client_name, status_code, COUNT(*) AS requests
FROM request_audit_logs
WHERE created_at >= NOW() - INTERVAL '24 hours'
GROUP BY client_name, status_code
ORDER BY client_name, status_code;

-- 2. Throttle rate (% of requests answered with 429) per tier
SELECT tier,
       COUNT(*)                                             AS total_requests,
       COUNT(*) FILTER (WHERE status_code = 429)            AS throttled,
       ROUND(100.0 * COUNT(*) FILTER (WHERE status_code = 429) / COUNT(*), 2) AS throttle_pct
FROM request_audit_logs
WHERE tier IS NOT NULL
GROUP BY tier
ORDER BY throttle_pct DESC;

-- 3. Top 10 busiest API keys in the last hour
SELECT api_key, client_name, COUNT(*) AS requests
FROM request_audit_logs
WHERE created_at >= NOW() - INTERVAL '1 hour'
GROUP BY api_key, client_name
ORDER BY requests DESC
LIMIT 10;

-- 4. Requests per minute (traffic shape) for the last 30 minutes
SELECT date_trunc('minute', created_at) AS minute,
       COUNT(*)                         AS requests,
       COUNT(*) FILTER (WHERE status_code = 429) AS throttled
FROM request_audit_logs
WHERE created_at >= NOW() - INTERVAL '30 minutes'
GROUP BY 1
ORDER BY 1;

-- 5. Authentication problems (unknown / deactivated keys) by source IP
SELECT client_ip, status_code, COUNT(*) AS attempts
FROM request_audit_logs
WHERE status_code IN (401, 403)
GROUP BY client_ip, status_code
ORDER BY attempts DESC
LIMIT 20;

-- 6. Most-used endpoints
SELECT http_method, endpoint, COUNT(*) AS hits
FROM request_audit_logs
GROUP BY http_method, endpoint
ORDER BY hits DESC;

-- 7. Clients that frequently hit their limit (candidates for a tier upgrade)
SELECT client_name, tier, COUNT(*) AS throttled_requests
FROM request_audit_logs
WHERE status_code = 429
  AND created_at >= NOW() - INTERVAL '7 days'
GROUP BY client_name, tier
HAVING COUNT(*) > 100
ORDER BY throttled_requests DESC;
```

## Design notes

* **Atomicity** – the whole read-refill-consume-write cycle happens inside one Lua script, so concurrent requests across many instances can never over-spend tokens.
* **Fail-open** – any Redis exception, `null` or malformed script reply returns "allowed" and logs an error. Switch to fail-closed by changing `RateLimiterService.tryConsume`.
* **Client cache** – the filter caches API-client rows in memory for `gateway.client-cache-ttl-seconds` (default 30 s) to avoid a database round-trip per request. Deactivating a client therefore takes up to that long to take effect (set it to `0` to disable caching). Changing a client's capacity or refill rate takes effect immediately after the cache expires.
* **Audit logging** – `AuditLogService.logRequest` is `@Async`; a slow or failing database never delays or breaks a request. Failures are logged and dropped.
* **Retry-After** – computed as `ceil(1 / refill_rate)` seconds, a safe upper bound for the next token becoming available.
* **Client IP** – the audit log trusts `X-Forwarded-For` when present; only deploy behind a proxy you control, or the value can be spoofed.
