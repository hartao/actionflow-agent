package com.actionflow.core.gateway.controller;

import com.actionflow.core.gateway.dto.response.HealthResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {

    private final String serviceName;

    HealthController(@Value("${spring.application.name}") String serviceName) {
        this.serviceName = serviceName;
    }

    @GetMapping("/health")
    HealthResponse health() {
        return new HealthResponse("UP", serviceName);
    }
}
