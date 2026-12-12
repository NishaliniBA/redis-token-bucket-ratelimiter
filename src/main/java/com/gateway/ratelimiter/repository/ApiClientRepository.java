package com.gateway.ratelimiter.repository;

import com.gateway.ratelimiter.model.ApiClient;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiClientRepository extends JpaRepository<ApiClient, String> {}