package com.actionflow.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** JWT 配置属性。 */
@ConfigurationProperties(prefix = "jwt")
public record JwtProperties(
        String secret,
        String issuer,
        Duration accessTokenTtl
) {
}
