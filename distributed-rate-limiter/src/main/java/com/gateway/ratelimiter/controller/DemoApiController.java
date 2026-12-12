package com.gateway.ratelimiter.controller;

import com.gateway.ratelimiter.filter.RateLimitFilter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class DemoApiController {

    @GetMapping("/data")
    public ResponseEntity<Map<String, Object>> getData(
            @RequestAttribute(name = RateLimitFilter.ATTR_CLIENT_NAME, required = false) String clientName,
            @RequestAttribute(name = RateLimitFilter.ATTR_TIER, required = false) String tier) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Protected data served successfully");
        body.put("client", clientName);
        body.put("tier", tier);
        body.put("timestamp", Instant.now().toString());
        return ResponseEntity.ok(body);
    }
}
