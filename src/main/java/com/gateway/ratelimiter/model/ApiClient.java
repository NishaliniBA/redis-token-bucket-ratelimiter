package com.gateway.ratelimiter.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "api_clients")
public class ApiClient {
    @Id
    private String apiKey;
    private String clientName;
    private String tier;
    private int bucketCapacity;
    private int refillRatePerSec;
    private boolean isActive;

    // Getters and Setters
    public String getApiKey() { return apiKey; }
    public String getClientName() { return clientName; }
    public String getTier() { return tier; }
    public int getBucketCapacity() { return bucketCapacity; }
    public int getRefillRatePerSec() { return refillRatePerSec; }
    public boolean isActive() { return isActive; }
}