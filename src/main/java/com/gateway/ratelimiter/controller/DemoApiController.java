package com.gateway.ratelimiter.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class DemoApiController {

    @GetMapping("/data")
    public Map<String, String> getProtectedData() {
        return Map.of("status", "success", "data", "Sensitive payload delivered through API Gateway");
    }
}