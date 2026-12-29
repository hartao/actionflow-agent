package com.actionflow.core.agent.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Agent Engine RestClient 配置。 */
@Configuration
@EnableConfigurationProperties(AgentGatewayProperties.class)
public class AgentGatewayConfig {

    @Bean
    RestClient.Builder agentEngineRestClientBuilder(AgentGatewayProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeoutMs());
        factory.setReadTimeout(properties.readTimeoutMs());
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory);
    }
}
