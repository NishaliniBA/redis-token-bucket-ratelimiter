package com.gateway.ratelimiter.filter;

import com.gateway.ratelimiter.model.ApiClient;
import com.gateway.ratelimiter.repository.ApiClientRepository;
import com.gateway.ratelimiter.service.AuditLogService;
import com.gateway.ratelimiter.service.RateLimiterService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final ApiClientRepository clientRepository;
    private final RateLimiterService rateLimiterService;
    private final AuditLogService auditLogService;

    public RateLimitFilter(ApiClientRepository clientRepository,
                           RateLimiterService rateLimiterService,
                           AuditLogService auditLogService) {
        this.clientRepository = clientRepository;
        this.rateLimiterService = rateLimiterService;
        this.auditLogService = auditLogService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String apiKey = request.getHeader("X-API-KEY");
        if (apiKey == null || apiKey.isBlank()) {
            response.sendError(HttpStatus.UNAUTHORIZED.value(), "Missing X-API-KEY header");
            return;
        }

        Optional<ApiClient> clientOpt = clientRepository.findById(apiKey);
        if (clientOpt.isEmpty() || !clientOpt.get().isActive()) {
            response.sendError(HttpStatus.FORBIDDEN.value(), "Invalid or inactive API Key");
            return;
        }

        ApiClient client = clientOpt.get();
        RateLimiterService.RateLimitResult result = rateLimiterService.tryConsume(client);

        // Attach standard Rate-Limit headers
        response.setHeader("X-RateLimit-Limit", String.valueOf(client.getBucketCapacity()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(result.remainingTokens()));

        if (!result.allowed()) {
            response.setHeader("Retry-After", "1");
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType("application/json");
            response.getWriter().write("{\"error\": \"Rate limit exceeded. Upgrade tier or retry later.\"}");
            auditLogService.logRequestAsync(apiKey, request.getRequestURI(), 429, 0);
            return;
        }

        auditLogService.logRequestAsync(apiKey, request.getRequestURI(), 200, (int) result.remainingTokens());
        filterChain.doFilter(request, response);
    }
}