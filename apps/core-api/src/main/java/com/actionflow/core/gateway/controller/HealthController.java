package com.actionflow.core.gateway.controller;

import com.actionflow.core.gateway.dto.response.HealthResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 健康检查接口。 */
@RestController
class HealthController {

    private final String serviceName;

    HealthController(@Value("${spring.application.name}") String serviceName) {
        this.serviceName = serviceName;
    }

    /** 返回服务名称和 UP 健康状态。 */
    @GetMapping("/health")
    HealthResponse health() {
        return new HealthResponse("UP", serviceName);
    }
}
