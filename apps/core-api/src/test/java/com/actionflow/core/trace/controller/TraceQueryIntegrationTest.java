package com.actionflow.core.trace.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 工具审计与 Outbox 只读查询的权限、过滤和脱敏集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = "classpath:trace-schema.sql")
class TraceQueryIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    );

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Test
    void shouldFilterExactTraceAndHidePayloadAndTruncateError() {
        insertAudit("trace-1", "call-old", "SUCCEEDED", null, "2026-01-01T00:00:00Z");
        insertAudit("trace-1", "call-new", "FAILED", "x".repeat(400), "2026-01-02T00:00:00Z");
        insertAudit("trace-2", "call-other", "SUCCEEDED", null, "2026-01-03T00:00:00Z");

        ResponseEntity<String> response = get("/api/traces/tool-calls?traceId=trace-1&limit=1", "APPROVER");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("call-new", "FAILED", "trace-1");
        assertThat(response.getBody()).doesNotContain("call-old", "call-other", "request-secret", "response-secret");
        assertThat(response.getBody()).contains("x".repeat(300));
        assertThat(response.getBody()).doesNotContain("x".repeat(301));
    }

    @Test
    void shouldReturnOutboxAndDeliveriesWithoutSensitiveContent() {
        jdbcTemplate.update("""
                INSERT INTO outbox_events (
                    dedupe_key, event_type, aggregate_type, aggregate_id, payload, status, last_error
                ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                """, "refund:RF-1:APPROVED", "REFUND_STATUS_CHANGED", "REFUND", "RF-1",
                "{\"secret\":\"outbox-secret\"}", "DELIVERED", "z".repeat(400));
        Long eventId = jdbcTemplate.queryForObject("SELECT id FROM outbox_events", Long.class);
        jdbcTemplate.update("""
                INSERT INTO notification_deliveries (event_id, channel, recipient, title, content)
                VALUES (?, ?, ?, ?, ?)
                """, eventId, "INTERNAL_LOG", "secret-recipient", "Refund approved", "secret-content");

        ResponseEntity<String> response = get("/api/traces/outbox?aggregateId=RF-1&limit=20", "ADMIN");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("RF-1", "REFUND_STATUS_CHANGED", "INTERNAL_LOG", "Refund approved");
        assertThat(response.getBody()).doesNotContain("outbox-secret", "secret-recipient", "secret-content", "payload");
        assertThat(response.getBody()).contains("z".repeat(300));
        assertThat(response.getBody()).doesNotContain("z".repeat(301));

        ResponseEntity<String> latest = get("/api/traces/outbox?limit=1", "ADMIN");
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody()).contains("RF-1");
    }

    @Test
    void shouldRejectInvalidQueryViewerAndAnonymousRequests() {
        ResponseEntity<String> missingTrace = get("/api/traces/tool-calls?limit=20", "APPROVER");
        ResponseEntity<String> excessiveLimit = get("/api/traces/outbox?limit=51", "APPROVER");
        ResponseEntity<String> viewer = get("/api/traces/tool-calls?traceId=trace-1", "VIEWER");
        ResponseEntity<String> anonymous = restTemplate.getForEntity("/api/traces/outbox", String.class);

        assertThat(missingTrace.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missingTrace.getBody()).contains("INVALID_TRACE_QUERY");
        assertThat(excessiveLimit.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(excessiveLimit.getBody()).contains("INVALID_TRACE_QUERY");
        assertThat(viewer.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private void insertAudit(String traceId, String callId, String status, String error, String createdAt) {
        jdbcTemplate.update("""
                INSERT INTO audit_tool_calls (
                    trace_id, thread_id, tool_call_id, tool_name, request_payload,
                    response_payload, status, error_message, latency_ms, created_at
                ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?)
                """, traceId, "thread-1", callId, "refund.apply", "{\"secret\":\"request-secret\"}",
                "{\"secret\":\"response-secret\"}", status, error, 12, OffsetDateTime.parse(createdAt));
    }

    private ResponseEntity<String> get(String path, String role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject(role.toLowerCase())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("roles", List.of(role))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }
}