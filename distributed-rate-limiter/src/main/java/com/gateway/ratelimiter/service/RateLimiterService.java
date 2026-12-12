package com.gateway.ratelimiter.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * Executes the atomic Redis Lua token-bucket script.
 *
 * <p>If Redis is unreachable or returns something unexpected the service
 * <b>fails open</b>: the request is allowed so that a cache outage does not
 * take the whole API down.</p>
 */
@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    static final String KEY_PREFIX = "rate_limit:";

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> tokenBucketScript;

    public RateLimiterService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setLocation(new ClassPathResource("scripts/token_bucket.lua"));
        this.tokenBucketScript.setResultType(List.class);
    }

    /**
     * Attempts to consume one token from the bucket belonging to {@code apiKey}.
     *
     * @param apiKey              the client's API key
     * @param bucketCapacity      maximum tokens in the bucket (burst size)
     * @param refillRatePerSecond tokens added per second
     * @return the decision; never {@code null}
     */
    public RateLimitResult tryConsume(String apiKey, int bucketCapacity, double refillRatePerSecond) {
        if (bucketCapacity <= 0 || refillRatePerSecond <= 0) {
            log.error("Invalid rate-limit configuration for client (capacity={}, refillRate={}); failing open",
                    bucketCapacity, refillRatePerSecond);
            return RateLimitResult.failOpen();
        }

        try {
            List<?> result = redisTemplate.execute(
                    tokenBucketScript,
                    Collections.singletonList(KEY_PREFIX + apiKey),
                    String.valueOf(bucketCapacity),
                    String.valueOf(refillRatePerSecond));

            if (result == null || result.size() < 2
                    || !(result.get(0) instanceof Number) || !(result.get(1) instanceof Number)) {
                log.warn("Unexpected result from token bucket script: {}; failing open", result);
                return RateLimitResult.failOpen();
            }

            boolean allowed = ((Number) result.get(0)).longValue() == 1L;
            long remaining = Math.max(0L, ((Number) result.get(1)).longValue());

            if (allowed) {
                return new RateLimitResult(true, remaining, 0L, false);
            }
            long retryAfter = Math.max(1L, (long) Math.ceil(1.0 / refillRatePerSecond));
            return new RateLimitResult(false, remaining, retryAfter, false);

        } catch (RuntimeException ex) {
            log.error("Redis rate-limit check failed; failing open: {}", ex.toString());
            return RateLimitResult.failOpen();
        }
    }

    /**
     * Outcome of a rate-limit check.
     *
     * @param allowed           whether the request may proceed
     * @param remainingTokens   whole tokens left after this decision (-1 when unknown)
     * @param retryAfterSeconds seconds to wait before retrying (0 when allowed)
     * @param failedOpen        true when the decision was made without Redis
     */
    public record RateLimitResult(boolean allowed, long remainingTokens, long retryAfterSeconds, boolean failedOpen) {

        public static RateLimitResult failOpen() {
            return new RateLimitResult(true, -1L, 0L, true);
        }
    }
}
