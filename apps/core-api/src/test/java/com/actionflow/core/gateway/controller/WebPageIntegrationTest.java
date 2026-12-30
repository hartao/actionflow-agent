package com.actionflow.core.gateway.controller;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证静态页面可公开读取，而 Agent 业务 API 仍保持鉴权。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef",
                "jwt.issuer=actionflow-core-api-test"
        }
)
class WebPageIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void shouldServePackagedWebAssetsWithoutAuthentication() {
        ResponseEntity<String> page = restTemplate.getForEntity("/", String.class);
        ResponseEntity<String> script = restTemplate.getForEntity("/app.js", String.class);

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("ActionFlow 售后 Agent", "统一 Java 网关", "订单与退款", "审批工作台", "受控退款申请", "审计与投递追踪");
        assertThat(script.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(script.getBody()).contains("consumeSse", "/api/agent/stream", "/api/orders/", "/api/approval-tickets", "/api/agent/guarded-refunds/apply", "/api/traces/");
    }

    @Test
    void shouldNotExposeAgentApiWithPublicWebAssets() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/agent/stream", new AgentQueryRequest("refund", "web-anonymous", null), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

}
