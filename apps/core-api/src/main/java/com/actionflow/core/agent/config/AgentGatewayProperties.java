package com.actionflow.core.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Python Agent Engine 网关连接配置。 */
@ConfigurationProperties(prefix = "agent.engine")
public record AgentGatewayProperties(
        String baseUrl,
        Integer connectTimeoutMs,
        Integer readTimeoutMs
) {
}
