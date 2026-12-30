package com.actionflow.core.agent.controller;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Java Agent SSE 转发集成测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
class AgentStreamIntegrationTest {

    private static HttpServer pythonServer;

    @BeforeAll
    static void startPythonServer() throws IOException {
        pythonServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pythonServer.createContext("/api/agent/stream", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (request.contains("thread-error")) {
                byte[] error = "{\"code\":\"INTERNAL_DETAILS_MUST_NOT_LEAK\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(503, error.length);
                exchange.getResponseBody().write(error);
                exchange.close();
                return;
            }
            byte[] body = ("event: node\ndata: {\"node\":\"retrieve\"}\n\n"
                    + "event: done\ndata: {\"status\":\"OK\"}\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        pythonServer.start();
    }

    @AfterAll
    static void stopPythonServer() {
        if (pythonServer != null) {
            pythonServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("agent.engine.base-url", () -> "http://127.0.0.1:" + pythonServer.getAddress().getPort());
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Test
    void shouldForwardSseEvents() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/agent/stream", new HttpEntity<>(new AgentQueryRequest("七天无理由退货", "thread-sse", 3), authorizedHeaders()), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType().toString()).contains("text/event-stream", "UTF-8");
        assertThat(response.getBody()).contains("event:node");
        assertThat(response.getBody()).contains("event:done");
        assertThat(response.getBody()).contains("retrieve");
    }

    @Test
    void shouldRequireAuthentication() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/agent/stream", new AgentQueryRequest("refund", "thread-anonymous", null), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldReturnPublicErrorEventWhenPythonFails() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/agent/stream",
                new HttpEntity<>(new AgentQueryRequest("refund", "thread-error", null), authorizedHeaders()),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("event:error");
        assertThat(response.getBody()).contains("AGENT_STREAM_UNAVAILABLE");
        assertThat(response.getBody()).doesNotContain("INTERNAL_DETAILS_MUST_NOT_LEAK");
    }

    private HttpHeaders authorizedHeaders() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject("stream-viewer")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("roles", List.of("VIEWER"))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }
}
