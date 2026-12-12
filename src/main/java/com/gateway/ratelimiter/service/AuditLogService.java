package com.gateway.ratelimiter.service;

import com.gateway.ratelimiter.model.RequestLog;
import com.gateway.ratelimiter.repository.RequestLogRepository;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class AuditLogService {

    private final RequestLogRepository logRepository;

    public AuditLogService(RequestLogRepository logRepository) {
        this.logRepository = logRepository;
    }

    @Async
    public void logRequestAsync(String apiKey, String endpoint, int status, int remainingTokens) {
        logRepository.save(new RequestLog(apiKey, endpoint, status, remainingTokens));
    }
}