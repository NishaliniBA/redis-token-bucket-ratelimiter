package com.gateway.ratelimiter;

import com.gateway.ratelimiter.service.RateLimiterService;
import com.gateway.ratelimiter.service.RateLimiterService.RateLimitResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimiterServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RateLimiterService service;

    @BeforeEach
    void setUp() {
        service = new RateLimiterService(redisTemplate);
    }

    @Test
    @DisplayName("Allowed request: script returns {1, remaining} and the right key/args are used")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void allowedRequest() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(List.of(1L, 9L));

        RateLimitResult result = service.tryConsume("key-1", 10, 2.0);

        assertTrue(result.allowed());
        assertEquals(9L, result.remainingTokens());
        assertEquals(0L, result.retryAfterSeconds());
        assertFalse(result.failedOpen());

        verify(redisTemplate).execute(any(RedisScript.class),
                eq(List.of("rate_limit:key-1")), eq("10"), eq("2.0"));
    }

    @Test
    @DisplayName("Exhausted bucket: script returns {0, 0} and a Retry-After of at least 1 second")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void rateLimitExhausted() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(List.of(0L, 0L));

        RateLimitResult result = service.tryConsume("key-2", 5, 0.5);

        assertFalse(result.allowed());
        assertEquals(0L, result.remainingTokens());
        assertEquals(2L, result.retryAfterSeconds()); // ceil(1 / 0.5)
        assertFalse(result.failedOpen());
    }

    @Test
    @DisplayName("Fail-open: Redis connection failure allows the request")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void failOpenWhenRedisIsDown() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Redis is down"));

        RateLimitResult result = service.tryConsume("key-3", 10, 1.0);

        assertTrue(result.allowed());
        assertTrue(result.failedOpen());
        assertEquals(-1L, result.remainingTokens());
    }

    @Test
    @DisplayName("Fail-open: null or malformed script result allows the request")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void failOpenOnMalformedResult() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(null);

        RateLimitResult result = service.tryConsume("key-4", 10, 1.0);

        assertTrue(result.allowed());
        assertTrue(result.failedOpen());
    }

    @Test
    @DisplayName("Fail-open: invalid limiter configuration never blocks traffic")
    void failOpenOnInvalidConfiguration() {
        RateLimitResult result = service.tryConsume("key-5", 0, 0.0);

        assertTrue(result.allowed());
        assertTrue(result.failedOpen());
    }
}
