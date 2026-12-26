package com.actionflow.core.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** 退款政策参数与 UTC 时钟配置。 */
@Configuration
@EnableConfigurationProperties(RefundPolicyProperties.class)
public class RefundPolicyConfig {

    @Bean
    Clock refundPolicyClock() {
        return Clock.systemUTC();
    }
}
