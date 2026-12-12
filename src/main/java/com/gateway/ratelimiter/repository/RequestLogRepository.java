package com.gateway.ratelimiter.repository;

import com.gateway.ratelimiter.model.RequestLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RequestLogRepository extends JpaRepository<RequestLog, Long> {}

