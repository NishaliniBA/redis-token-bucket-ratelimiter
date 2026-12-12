-- Atomic Token Bucket rate limiter.
--
-- KEYS[1] : bucket key (hash with fields: tokens, last_refill)
-- ARGV[1] : bucket_capacity   - maximum number of tokens the bucket can hold
-- ARGV[2] : refill_rate       - tokens added per second (may be fractional)
--
-- Returns : { allowed (1|0), remaining_tokens (integer, floored) }
--
-- Time is read from the Redis server clock (TIME) so that all application
-- instances share a single source of truth and clock skew cannot matter.

local key             = KEYS[1]
local bucket_capacity = tonumber(ARGV[1])
local refill_rate     = tonumber(ARGV[2])
local requested       = 1

local time   = redis.call('TIME')
local now_ms = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

local bucket      = redis.call('HMGET', key, 'tokens', 'last_refill')
local tokens      = tonumber(bucket[1])
local last_refill = tonumber(bucket[2])

-- First request for this key: start with a full bucket.
if tokens == nil or last_refill == nil then
    tokens      = bucket_capacity
    last_refill = now_ms
end

-- Refill based on elapsed time, capped at bucket_capacity.
local elapsed_ms = math.max(0, now_ms - last_refill)
tokens = math.min(bucket_capacity, tokens + (elapsed_ms / 1000.0) * refill_rate)

-- Consume a single token if available.
local allowed = 0
if tokens >= requested then
    tokens  = tokens - requested
    allowed = 1
end

redis.call('HMSET', key, 'tokens', tostring(tokens), 'last_refill', tostring(now_ms))

-- Expire idle buckets: the time needed to fully refill, plus a safety margin.
local ttl_seconds = 3600
if refill_rate > 0 then
    ttl_seconds = math.ceil(bucket_capacity / refill_rate) + 60
end
redis.call('EXPIRE', key, ttl_seconds)

return { allowed, math.floor(tokens) }
