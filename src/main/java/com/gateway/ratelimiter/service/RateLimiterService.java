package com.gateway.ratelimiter.service;

import com.gateway.ratelimiter.model.ApiClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Service
public class RateLimiterService {

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> tokenBucketScript;

    public record RateLimitResult(boolean allowed, long remainingTokens) {}

    public RateLimiterService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setLocation(new ClassPathResource("scripts/token_bucket.lua"));
        this.tokenBucketScript.setResultType(List.class);
    }

    public RateLimitResult tryConsume(ApiClient client) {
        String redisKey = "rate_limit:" + client.getApiKey();
        long nowMillis = Instant.now().toEpochMilli();

        List<Long> result = redisTemplate.execute(
                tokenBucketScript,
                Collections.singletonList(redisKey),
                String.valueOf(client.getBucketCapacity()),
                String.valueOf(client.getRefillRatePerSec()),
                String.valueOf(nowMillis)
        );

        if (result == null || result.size() < 2) {
            // Fail-open strategy if Redis encounters an issue
            return new RateLimitResult(true, client.getBucketCapacity());
        }

        boolean allowed = result.get(0) == 1L;
        long remaining = result.get(1);
        return new RateLimitResult(allowed, remaining);
    }
}

