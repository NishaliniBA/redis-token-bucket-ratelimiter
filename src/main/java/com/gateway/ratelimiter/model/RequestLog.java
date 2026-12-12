package com.gateway.ratelimiter.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "request_audit_logs")
public class RequestLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String apiKey;
    private String endpoint;
    private int httpStatus;
    private int remainingTokens;
    private LocalDateTime createdAt = LocalDateTime.now();

    public RequestLog() {}

    public RequestLog(String apiKey, String endpoint, int httpStatus, int remainingTokens) {
        this.apiKey = apiKey;
        this.endpoint = endpoint;
        this.httpStatus = httpStatus;
        this.remainingTokens = remainingTokens;
    }
}