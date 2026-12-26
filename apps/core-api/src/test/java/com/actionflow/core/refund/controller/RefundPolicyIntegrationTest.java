package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 退款资格评估接口集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:refund-schema.sql"})
class RefundPolicyIntegrationTest {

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
    void setUpDeliveredOrder() {
        jdbcTemplate.update("""
                UPDATE orders
                SET ordered_at = now() - interval '10 days', delivered_at = now() - interval '5 days'
                WHERE order_no = 'AF-DEMO-10001'
                """);
    }

    @Test
    void shouldEvaluateEligibleOrder() {
        ResponseEntity<RefundEligibilityResponse> response = evaluate("AF-DEMO-10001");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().decision()).isEqualTo("ELIGIBLE");
        assertThat(response.getBody().reasonCode()).isEqualTo("OK");
        assertThat(response.getBody().refundableAmount()).isEqualByComparingTo("199.00");
        assertThat(response.getBody().autoApprovalLimit()).isEqualByComparingTo("500.00");
        assertThat(response.getBody().deliveryDeadline()).isNotNull();
    }

    @Test
    void shouldSubtractOnlyReservedRefundStatuses() {
        insertRefund("req-succeeded", "RF-SUCCEEDED", "50.00", "SUCCEEDED");
        insertRefund("req-rejected", "RF-REJECTED", "100.00", "REJECTED");

        ResponseEntity<RefundEligibilityResponse> response = evaluate("AF-DEMO-10001");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().reservedRefundAmount()).isEqualByComparingTo("50.00");
        assertThat(response.getBody().refundableAmount()).isEqualByComparingTo("149.00");
    }

    @Test
    void shouldReturnNotFoundForUnknownOrder() {
        ResponseEntity<String> response = restTemplate.exchange(
                "/api/orders/AF-UNKNOWN/refund-eligibility", HttpMethod.GET, authorized(), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":\"ORDER_NOT_FOUND\"");
    }

    @Test
    void shouldRejectAnonymousEvaluation() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/orders/AF-DEMO-10001/refund-eligibility", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("\"code\":\"UNAUTHORIZED\"");
    }

    private ResponseEntity<RefundEligibilityResponse> evaluate(String orderNo) {
        return restTemplate.exchange("/api/orders/" + orderNo + "/refund-eligibility",
                HttpMethod.GET, authorized(), RefundEligibilityResponse.class);
    }

    private HttpEntity<Void> authorized() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject("policy-viewer")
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

    private void insertRefund(String requestId, String refundNo, String amount, String status) {
        Long orderId = jdbcTemplate.queryForObject(
                "SELECT id FROM orders WHERE order_no = 'AF-DEMO-10001'", Long.class);
        jdbcTemplate.update("""
                INSERT INTO refund_idempotency_log (request_id, order_id, request_hash)
                VALUES (?, ?, ?)
                """, requestId, orderId, "a".repeat(64));
        jdbcTemplate.update("""
                INSERT INTO refund_records (refund_no, order_id, request_id, amount, reason, status)
                VALUES (?, ?, ?, ?, 'Policy integration test', ?)
                """, refundNo, orderId, requestId, new BigDecimal(amount), status);
    }
}
