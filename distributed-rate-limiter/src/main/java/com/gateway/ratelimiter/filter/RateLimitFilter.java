package com.gateway.ratelimiter.filter;

import com.gateway.ratelimiter.model.ApiClient;
import com.gateway.ratelimiter.repository.ApiClientRepository;
import com.gateway.ratelimiter.service.AuditLogService;
import com.gateway.ratelimiter.service.RateLimiterService;
import com.gateway.ratelimiter.service.RateLimiterService.RateLimitResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Gateway middleware protecting every {@code /api/**} endpoint.
 *
 * <ul>
 *   <li>401 - missing or unknown {@code X-API-KEY}</li>
 *   <li>403 - known key whose client is deactivated</li>
 *   <li>429 - token bucket exhausted (with {@code Retry-After})</li>
 *   <li>otherwise the request is forwarded</li>
 * </ul>
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    public static final String API_KEY_HEADER = "X-API-KEY";
    public static final String LIMIT_HEADER = "X-RateLimit-Limit";
    public static final String REMAINING_HEADER = "X-RateLimit-Remaining";
    public static final String RETRY_AFTER_HEADER = "Retry-After";

    public static final String ATTR_CLIENT_NAME = "gateway.clientName";
    public static final String ATTR_TIER = "gateway.tier";

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final int MAX_API_KEY_LENGTH = 64;

    private final ApiClientRepository apiClientRepository;
    private final RateLimiterService rateLimiterService;
    private final AuditLogService auditLogService;
    private final long cacheTtlMillis;
    private final ConcurrentMap<String, CachedClient> clientCache = new ConcurrentHashMap<>();

    public RateLimitFilter(ApiClientRepository apiClientRepository,
                           RateLimiterService rateLimiterService,
                           AuditLogService auditLogService,
                           @Value("${gateway.client-cache-ttl-seconds:30}") long cacheTtlSeconds) {
        this.apiClientRepository = apiClientRepository;
        this.rateLimiterService = rateLimiterService;
        this.auditLogService = auditLogService;
        this.cacheTtlMillis = Math.max(0L, cacheTtlSeconds) * 1000L;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        String apiKey = request.getHeader(API_KEY_HEADER);

        // ---- 401: missing / malformed / unknown key -------------------------------------------
        if (apiKey == null || apiKey.isBlank() || apiKey.length() > MAX_API_KEY_LENGTH) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized",
                    "Missing or invalid X-API-KEY header");
            audit(request, apiKey, null, HttpServletResponse.SC_UNAUTHORIZED, false, null);
            return;
        }

        Optional<ApiClient> clientOpt = resolveClient(apiKey);
        if (clientOpt.isEmpty()) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized",
                    "Missing or invalid X-API-KEY header");
            audit(request, apiKey, null, HttpServletResponse.SC_UNAUTHORIZED, false, null);
            return;
        }
        ApiClient client = clientOpt.get();

        // ---- 403: deactivated client -----------------------------------------------------------
        if (!client.isActive()) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "Forbidden",
                    "API key is deactivated");
            audit(request, apiKey, client, HttpServletResponse.SC_FORBIDDEN, false, null);
            return;
        }

        // ---- Rate limit ------------------------------------------------------------------------
        RateLimitResult result = rateLimiterService.tryConsume(
                apiKey, client.getBucketCapacity(), client.getRefillRatePerSecond());

        response.setHeader(LIMIT_HEADER, String.valueOf(client.getBucketCapacity()));

        // ---- 429: bucket exhausted -------------------------------------------------------------
        if (!result.allowed()) {
            response.setHeader(REMAINING_HEADER, String.valueOf(result.remainingTokens()));
            response.setHeader(RETRY_AFTER_HEADER, String.valueOf(result.retryAfterSeconds()));
            writeError(response, 429, "Too Many Requests",
                    "Rate limit exceeded for tier " + client.getTier()
                            + ". Retry after " + result.retryAfterSeconds() + " second(s)");
            audit(request, apiKey, client, 429, false, (int) result.remainingTokens());
            return;
        }

        // ---- Allowed: forward ------------------------------------------------------------------
        if (!result.failedOpen()) {
            response.setHeader(REMAINING_HEADER, String.valueOf(result.remainingTokens()));
        }
        request.setAttribute(ATTR_CLIENT_NAME, client.getClientName());
        request.setAttribute(ATTR_TIER, client.getTier());

        Integer remaining = result.failedOpen() ? null : (int) result.remainingTokens();
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            audit(request, apiKey, client, status, true, remaining);
        }
    }

    private Optional<ApiClient> resolveClient(String apiKey) {
        long now = System.currentTimeMillis();
        CachedClient cached = clientCache.get(apiKey);
        if (cached != null && cached.expiresAtMillis() > now) {
            return Optional.of(cached.client());
        }
        Optional<ApiClient> found = apiClientRepository.findByApiKey(apiKey);
        if (found.isPresent()) {
            clientCache.put(apiKey, new CachedClient(found.get(), now + cacheTtlMillis));
        } else {
            clientCache.remove(apiKey);
        }
        return found;
    }

    private void audit(HttpServletRequest request, String apiKey, ApiClient client,
                       int status, boolean allowed, Integer remaining) {
        try {
            auditLogService.logRequest(
                    truncate(apiKey, MAX_API_KEY_LENGTH),
                    client != null ? client.getClientName() : null,
                    client != null ? client.getTier() : null,
                    truncate(request.getMethod(), 10),
                    truncate(request.getRequestURI(), 255),
                    status,
                    allowed,
                    remaining,
                    truncate(extractClientIp(request), 64));
        } catch (RuntimeException ex) {
            // Auditing must never break request handling (e.g. executor queue full).
            log.warn("Could not schedule audit log: {}", ex.toString());
        }
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static void writeError(HttpServletResponse response, int status,
                                   String error, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(String.format(
                "{\"status\":%d,\"error\":\"%s\",\"message\":\"%s\"}", status, error, message));
        response.getWriter().flush();
    }

    private record CachedClient(ApiClient client, long expiresAtMillis) {
    }
}
