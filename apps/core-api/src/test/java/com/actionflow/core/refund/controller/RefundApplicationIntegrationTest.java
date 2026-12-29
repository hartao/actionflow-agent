package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.request.RefundApplicationRequest;
import com.actionflow.core.refund.dto.response.RefundApplicationResponse;
import com.actionflow.core.refund.service.RefundApplicationService;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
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
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 退款申请事务、幂等与并发集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:refund-schema.sql", "classpath:auth-schema.sql", "classpath:approval-schema.sql", "classpath:outbox-schema.sql"})
class RefundApplicationIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    );

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private RefundApplicationService refundApplicationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtEncoder jwtEncoder;

    @BeforeEach
    void setUpOrder() {
        jdbcTemplate.update("""
                UPDATE orders
                SET total_amount = 199.00, ordered_at = now() - interval '10 days',
                    delivered_at = now() - interval '5 days'
                WHERE order_no = 'AF-DEMO-10001'
                """);
    }

    @Test
    void shouldCreateApprovedRefundAndReplaySameResponse() {
        RefundApplicationRequest request = request("request-create-1");

        ResponseEntity<RefundApplicationResponse> first = post(request, "APPROVER");
        ResponseEntity<RefundApplicationResponse> replay = post(request, "APPROVER");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).isNotNull();
        assertThat(first.getBody().status()).isEqualTo("APPROVED");
        assertThat(first.getBody().decision()).isEqualTo("ELIGIBLE");
        assertThat(first.getBody().amount()).isEqualByComparingTo("199.00");
        assertThat(first.getBody().refundNo()).isNotBlank();
        assertThat(replay.getBody()).isEqualTo(first.getBody());
        assertThat(count("refund_records")).isEqualTo(1);
        assertThat(count("refund_idempotency_log")).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refund_idempotency_log WHERE response_snapshot IS NOT NULL", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void shouldCreatePendingApprovalWhenAmountExceedsLimit() {
        jdbcTemplate.update("UPDATE orders SET total_amount = 600.00 WHERE order_no = 'AF-DEMO-10001'");

        RefundApplicationRequest request = request("request-review-1");
        ResponseEntity<RefundApplicationResponse> response = post(request, "ADMIN");
        ResponseEntity<RefundApplicationResponse> replay = post(request, "ADMIN");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("PENDING_APPROVAL");
        assertThat(response.getBody().decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(response.getBody().policyReasonCode()).isEqualTo("AMOUNT_LIMIT_EXCEEDED");
        assertThat(response.getBody().approvalTicketNo()).isNotBlank();
        assertThat(count("approval_tickets")).isEqualTo(1);
        assertThat(replay.getBody()).isEqualTo(response.getBody());
    }

    @Test
    void shouldStoreRejectedResultWithoutRefundRecord() {
        jdbcTemplate.update("UPDATE orders SET delivered_at = now() - interval '8 days' WHERE order_no = 'AF-DEMO-10001'");

        ResponseEntity<RefundApplicationResponse> response = post(request("request-reject-1"), "APPROVER");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().decision()).isEqualTo("REJECTED");
        assertThat(response.getBody().policyReasonCode()).isEqualTo("DELIVERY_WINDOW_EXPIRED");
        assertThat(response.getBody().refundNo()).isNull();
        assertThat(count("refund_records")).isZero();
        assertThat(count("refund_idempotency_log")).isEqualTo(1);
    }

    @Test
    void sameRequestIdWithDifferentOrderShouldReturnConflict() {
        insertSecondOrder();
        post(request("request-conflict-1"), "APPROVER");
        RefundApplicationRequest differentOrder = new RefundApplicationRequest(
                "AF-DEMO-10002", "SEVEN_DAY_NO_REASON", "request-conflict-1");

        ResponseEntity<String> response = postForError(differentOrder, "APPROVER");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("\"code\":\"IDEMPOTENCY_CONFLICT\"");
        assertThat(count("refund_records")).isEqualTo(1);
    }

    @Test
    void modelSuppliedAmountShouldBeRejected() {
        String json = """
                {"orderNo":"AF-DEMO-10001","reasonCode":"SEVEN_DAY_NO_REASON",
                 "requestId":"request-amount-1","amount":0.01,"eligible":true}
                """;
        HttpHeaders headers = authorizedHeaders("APPROVER");
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/refunds", new HttpEntity<>(json, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"code\":\"INVALID_REQUEST\"");
        assertThat(count("refund_idempotency_log")).isZero();
    }

    @Test
    void viewerShouldNotSubmitRefundApplication() {
        ResponseEntity<String> response = postForError(request("request-viewer-1"), "VIEWER");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("\"code\":\"ACCESS_DENIED\"");
        assertThat(count("refund_idempotency_log")).isZero();
    }

    @Test
    void unsupportedReasonShouldBeRejected() {
        RefundApplicationRequest request = new RefundApplicationRequest(
                "AF-DEMO-10001", "MODEL_MADE_UP_REASON", "request-reason-1");

        ResponseEntity<String> response = postForError(request, "APPROVER");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"code\":\"UNSUPPORTED_REASON_CODE\"");
    }

    @Test
    void concurrentSameRequestShouldCreateOnlyOneRefund() throws Exception {
        RefundApplicationRequest request = request("request-concurrent-same");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Callable<RefundApplicationResponse>> tasks = List.of(
                    () -> refundApplicationService.apply(request),
                    () -> refundApplicationService.apply(request)
            );

            List<RefundApplicationResponse> responses = executor.invokeAll(tasks).stream()
                    .map(future -> {
                        try {
                            return future.get();
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    })
                    .toList();

            assertThat(responses.get(0)).isEqualTo(responses.get(1));
            assertThat(count("refund_records")).isEqualTo(1);
            assertThat(count("refund_idempotency_log")).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDifferentRequestsShouldNotExceedOrderAmount() throws Exception {
        List<Callable<RefundApplicationResponse>> tasks = List.of(
                () -> refundApplicationService.apply(request("request-concurrent-a")),
                () -> refundApplicationService.apply(request("request-concurrent-b"))
        );
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<String> decisions = executor.invokeAll(tasks).stream()
                    .map(future -> {
                        try {
                            return future.get().decision();
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    })
                    .toList();

            assertThat(decisions).containsExactlyInAnyOrder("ELIGIBLE", "REJECTED");
            assertThat(count("refund_records")).isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(amount), 0) FROM refund_records", java.math.BigDecimal.class))
                    .isEqualByComparingTo("199.00");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void databaseFailureShouldRollbackIdempotencyLogAndRefund() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_refund_insert() RETURNS trigger AS $$
                BEGIN
                    RAISE EXCEPTION 'simulated refund insert failure';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER trg_fail_refund_insert
                BEFORE INSERT ON refund_records
                FOR EACH ROW EXECUTE FUNCTION fail_refund_insert()
                """);
        try {
            assertThatThrownBy(() -> refundApplicationService.apply(request("request-rollback-1")))
                    .isInstanceOf(DataAccessException.class);
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_fail_refund_insert ON refund_records");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_refund_insert()");
        }

        assertThat(count("refund_records")).isZero();
        assertThat(count("refund_idempotency_log")).isZero();
    }
    private RefundApplicationRequest request(String requestId) {
        return new RefundApplicationRequest("AF-DEMO-10001", "SEVEN_DAY_NO_REASON", requestId);
    }

    private ResponseEntity<RefundApplicationResponse> post(RefundApplicationRequest request, String role) {
        return restTemplate.postForEntity("/api/refunds",
                new HttpEntity<>(request, authorizedHeaders(role)), RefundApplicationResponse.class);
    }

    private ResponseEntity<String> postForError(RefundApplicationRequest request, String role) {
        return restTemplate.exchange("/api/refunds", HttpMethod.POST,
                new HttpEntity<>(request, authorizedHeaders(role)), String.class);
    }

    private HttpHeaders authorizedHeaders(String role) {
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
        return headers;
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private void insertSecondOrder() {
        jdbcTemplate.update("""
                INSERT INTO orders (
                    order_no, customer_ref, item_summary, total_amount, currency, status, ordered_at, delivered_at
                ) VALUES (
                    'AF-DEMO-10002', 'demo-customer-2', 'Second demo order', 99.00, 'CNY', 'COMPLETED',
                    now() - interval '10 days', now() - interval '5 days'
                )
                """);
    }
}
