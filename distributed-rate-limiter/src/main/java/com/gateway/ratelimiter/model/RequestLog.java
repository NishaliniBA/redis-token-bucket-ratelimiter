package com.gateway.ratelimiter.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "request_audit_logs")
public class RequestLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "api_key", length = 64)
    private String apiKey;

    @Column(name = "client_name", length = 100)
    private String clientName;

    @Column(name = "tier", length = 20)
    private String tier;

    @Column(name = "http_method", nullable = false, length = 10)
    private String httpMethod;

    @Column(name = "endpoint", nullable = false, length = 255)
    private String endpoint;

    @Column(name = "status_code", nullable = false)
    private int statusCode;

    @Column(name = "allowed", nullable = false)
    private boolean allowed;

    @Column(name = "remaining_tokens")
    private Integer remainingTokens;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RequestLog() {
        // required by JPA
    }

    public RequestLog(String apiKey, String clientName, String tier, String httpMethod,
                      String endpoint, int statusCode, boolean allowed,
                      Integer remainingTokens, String clientIp) {
        this.apiKey = apiKey;
        this.clientName = clientName;
        this.tier = tier;
        this.httpMethod = httpMethod;
        this.endpoint = endpoint;
        this.statusCode = statusCode;
        this.allowed = allowed;
        this.remainingTokens = remainingTokens;
        this.clientIp = clientIp;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getApiKey() {
        return apiKey;
    }

    public String getClientName() {
        return clientName;
    }

    public String getTier() {
        return tier;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public boolean isAllowed() {
        return allowed;
    }

    public Integer getRemainingTokens() {
        return remainingTokens;
    }

    public String getClientIp() {
        return clientIp;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
