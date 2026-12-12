package com.gateway.ratelimiter.service;

import com.gateway.ratelimiter.model.RequestLog;
import com.gateway.ratelimiter.repository.RequestLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Persists request audit records without blocking the request thread.
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final RequestLogRepository requestLogRepository;

    public AuditLogService(RequestLogRepository requestLogRepository) {
        this.requestLogRepository = requestLogRepository;
    }

    @Async
    public void logRequest(String apiKey, String clientName, String tier, String httpMethod,
                           String endpoint, int statusCode, boolean allowed,
                           Integer remainingTokens, String clientIp) {
        try {
            RequestLog entry = new RequestLog(apiKey, clientName, tier, httpMethod, endpoint,
                    statusCode, allowed, remainingTokens, clientIp);
            requestLogRepository.save(entry);
        } catch (RuntimeException ex) {
            log.error("Failed to persist audit log (endpoint={}, status={}): {}",
                    endpoint, statusCode, ex.toString());
        }
    }
}
