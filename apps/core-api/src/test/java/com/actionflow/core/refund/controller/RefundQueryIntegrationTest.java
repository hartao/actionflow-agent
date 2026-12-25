package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.response.OrderRefundsResponse;
import org.junit.jupiter.api.BeforeEach;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 退款进度查询接口集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:refund-schema.sql"})
class RefundQueryIntegrationTest {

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

    @BeforeEach
    void setUpRefunds() {
        Long orderId = jdbcTemplate.queryForObject(
                "SELECT id FROM orders WHERE order_no = 'AF-DEMO-10001'", Long.class);
        insertRefund(orderId, "req-old", "RF-DEMO-OLD", "50.00", "Previous refund",
                "SUCCEEDED", null, "AUTO", "2026-01-03T10:00:00Z");
        insertRefund(orderId, "req-new", "RF-DEMO-NEW", "199.00", "Latest refund",
                "PENDING_APPROVAL", "thread-demo-1", "AI", "2026-01-04T10:00:00Z");
    }

    @Test
    void shouldReturnRefundProgressInDescendingOrder() {
        ResponseEntity<OrderRefundsResponse> response = getRefunds("AF-DEMO-10001");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().orderNo()).isEqualTo("AF-DEMO-10001");
        assertThat(response.getBody().currency()).isEqualTo("CNY");
        assertThat(response.getBody().refunds()).hasSize(2);
        assertThat(response.getBody().refunds().get(0).refundNo()).isEqualTo("RF-DEMO-NEW");
        assertThat(response.getBody().refunds().get(0).amount()).isEqualByComparingTo("199.00");
        assertThat(response.getBody().refunds().get(0).status()).isEqualTo("PENDING_APPROVAL");
        assertThat(response.getBody().refunds().get(0).threadId()).isEqualTo("thread-demo-1");
        assertThat(response.getBody().refunds().get(0).decisionSource()).isEqualTo("AI");
        assertThat(response.getBody().refunds().get(0).createdAt())
                .isEqualTo(OffsetDateTime.parse("2026-01-04T10:00:00Z"));
        assertThat(response.getBody().refunds().get(1).refundNo()).isEqualTo("RF-DEMO-OLD");
    }

    @Test
    void shouldReturnEmptyListWhenOrderHasNoRefunds() {
        jdbcTemplate.update("DELETE FROM refund_records");
        jdbcTemplate.update("DELETE FROM refund_idempotency_log");

        ResponseEntity<OrderRefundsResponse> response = getRefunds("AF-DEMO-10001");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().refunds()).isEmpty();
    }

    @Test
    void shouldReturnNotFoundWhenOrderDoesNotExist() {
        ResponseEntity<String> response = restTemplate.exchange(
                "/api/orders/AF-UNKNOWN/refunds", HttpMethod.GET, authorized(), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":\"ORDER_NOT_FOUND\"");
    }

    @Test
    void shouldRejectAnonymousRefundQuery() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/orders/AF-DEMO-10001/refunds", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("\"code\":\"UNAUTHORIZED\"");
    }

    private ResponseEntity<OrderRefundsResponse> getRefunds(String orderNo) {
        return restTemplate.exchange("/api/orders/" + orderNo + "/refunds",
                HttpMethod.GET, authorized(), OrderRefundsResponse.class);
    }

    private HttpEntity<Void> authorized() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject("refund-viewer")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("roles", List.of("VIEWER"))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(headers);
    }

    private void insertRefund(
            Long orderId,
            String requestId,
            String refundNo,
            String amount,
            String reason,
            String status,
            String threadId,
            String decisionSource,
            String createdAt
    ) {
        jdbcTemplate.update("""
                INSERT INTO refund_idempotency_log (request_id, order_id, request_hash)
                VALUES (?, ?, ?)
                """, requestId, orderId, "a".repeat(64));
        OffsetDateTime timestamp = OffsetDateTime.parse(createdAt);
        jdbcTemplate.update("""
                INSERT INTO refund_records (
                    refund_no, order_id, request_id, amount, reason, status,
                    thread_id, decision_source, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, refundNo, orderId, requestId, new BigDecimal(amount), reason, status,
                threadId, decisionSource, timestamp, timestamp);
    }
}
