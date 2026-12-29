package com.actionflow.core.approval.controller;

import com.actionflow.core.approval.dto.request.ApprovalDecisionRequest;
import com.actionflow.core.approval.dto.request.ApprovalReviewRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;
import com.actionflow.core.approval.exception.ApprovalStateConflictException;
import com.actionflow.core.approval.service.ApprovalReviewService;
import com.actionflow.core.approval.service.ApprovalTicketService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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

/** 人工审批状态机与并发集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:refund-schema.sql", "classpath:auth-schema.sql", "classpath:approval-schema.sql", "classpath:outbox-schema.sql"})
class ApprovalWorkflowIntegrationTest {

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
    private ApprovalTicketService approvalTicketService;

    @Autowired
    private ApprovalReviewService approvalReviewService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("UPDATE orders SET total_amount = 600.00 WHERE order_no = 'AF-DEMO-10001'");
        jdbcTemplate.update("UPDATE orders SET ordered_at = now() - interval '10 days', delivered_at = now() - interval '5 days'");
        jdbcTemplate.update("""
                INSERT INTO sys_user (username, password_hash, display_name, role, status)
                VALUES ('approver', ?, 'Test Approver', 'APPROVER', 1)
                """, passwordEncoder.encode("approver-password"));
    }

    @Test
    void shouldListPendingTicketWithRefundAndOrder() {
        RefundApplicationResponse application = createPendingApplication();

        ResponseEntity<ApprovalTicketView[]> response = restTemplate.exchange(
                "/api/approval-tickets?status=PENDING", HttpMethod.GET,
                new HttpEntity<>(authorizedHeaders("APPROVER", "approver")), ApprovalTicketView[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        ApprovalTicketView ticket = response.getBody()[0];
        assertThat(ticket.getTicketNo()).isEqualTo(application.approvalTicketNo());
        assertThat(ticket.getRefundNo()).isEqualTo(application.refundNo());
        assertThat(ticket.getOrderNo()).isEqualTo("AF-DEMO-10001");
        assertThat(ticket.getAmount()).isEqualByComparingTo("600.00");
        assertThat(ticket.getStatus()).isEqualTo("PENDING");
        assertThat(ticket.getRefundStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(ticket.getProposedPayload()).contains("AMOUNT_LIMIT_EXCEEDED");
    }

    @Test
    void shouldApprovePendingTicketAndRefund() {
        String ticketNo = createPendingApplication().approvalTicketNo();

        ResponseEntity<ApprovalTicketView> response = decide(
                ticketNo, new ApprovalDecisionRequest("APPROVE", "Verified manually"), "APPROVER", "approver");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo("APPROVED");
        assertThat(response.getBody().getRefundStatus()).isEqualTo("APPROVED");
        assertThat(response.getBody().getApproverUsername()).isEqualTo("approver");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT decision_source || ':' || version FROM refund_records", String.class))
                .isEqualTo("HUMAN:1");
    }

    @Test
    void shouldRejectPendingTicketAndRefund() {
        String ticketNo = createPendingApplication().approvalTicketNo();

        ResponseEntity<ApprovalTicketView> response = decide(
                ticketNo, new ApprovalDecisionRequest("REJECT", "Policy not satisfied"), "APPROVER", "approver");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo("REJECTED");
        assertThat(response.getBody().getRefundStatus()).isEqualTo("REJECTED");
    }

    @Test
    void viewerShouldNotDecideTicket() {
        String ticketNo = createPendingApplication().approvalTicketNo();

        ResponseEntity<String> response = decideForError(
                ticketNo, new ApprovalDecisionRequest("APPROVE", "Forbidden"), "VIEWER", "viewer");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("\"code\":\"ACCESS_DENIED\"");
    }

    @Test
    void duplicateDecisionShouldReturnConflict() {
        String ticketNo = createPendingApplication().approvalTicketNo();
        decide(ticketNo, new ApprovalDecisionRequest("APPROVE", "First decision"), "APPROVER", "approver");

        ResponseEntity<String> second = decideForError(
                ticketNo, new ApprovalDecisionRequest("REJECT", "Second decision"), "APPROVER", "approver");

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(second.getBody()).contains("\"code\":\"APPROVAL_STATE_CONFLICT\"");
    }

    @Test
    void concurrentDecisionsShouldKeepTicketAndRefundConsistent() throws Exception {
        String ticketNo = createPendingApplication().approvalTicketNo();
        List<Callable<String>> tasks = List.of(
                () -> decideSafely(ticketNo, "APPROVE"),
                () -> decideSafely(ticketNo, "REJECT")
        );
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<String> results = executor.invokeAll(tasks).stream()
                    .map(future -> {
                        try {
                            return future.get();
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    })
                    .toList();

            assertThat(results).containsExactlyInAnyOrder("SUCCESS", "CONFLICT");
            String ticketStatus = jdbcTemplate.queryForObject(
                    "SELECT status FROM approval_tickets WHERE ticket_no = ?", String.class, ticketNo);
            String refundStatus = jdbcTemplate.queryForObject(
                    "SELECT status FROM refund_records", String.class);
            assertThat(ticketStatus).isEqualTo(refundStatus);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void unknownTicketShouldReturnNotFound() {
        ResponseEntity<String> response = decideForError(
                "AT-UNKNOWN", new ApprovalDecisionRequest("APPROVE", "Unknown"), "APPROVER", "approver");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":\"APPROVAL_TICKET_NOT_FOUND\"");
    }

    @Test
    void invalidDecisionShouldReturnValidationError() {
        ResponseEntity<String> response = decideForError(
                "AT-UNKNOWN", new ApprovalDecisionRequest("MODIFY", "Invalid"), "APPROVER", "approver");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"code\":\"VALIDATION_ERROR\"");
    }

    @Test
    void genericReviewShouldBeIdempotentAndListableWithoutRefund() {
        ApprovalReviewRequest request = new ApprovalReviewRequest(
                "trace-generic-1", "call-generic-1", "LOW_CONFIDENCE",
                null, "policy-search", "Retrieval confidence is low");
        ApprovalTicketView first = approvalReviewService.createReview(request);
        ApprovalTicketView second = approvalReviewService.createReview(request);

        assertThat(second.getTicketNo()).isEqualTo(first.getTicketNo());
        assertThat(second.getStatus()).isEqualTo("PENDING");
        assertThat(second.getRefundStatus()).isNull();
        assertThat(second.getOrderNo()).isNull();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM approval_tickets", Integer.class))
                .isEqualTo(1);
        ResponseEntity<ApprovalTicketView[]> list = restTemplate.exchange(
                "/api/approval-tickets?status=PENDING", HttpMethod.GET,
                new HttpEntity<>(authorizedHeaders("APPROVER", "approver")), ApprovalTicketView[].class);
        assertThat(list.getBody()).hasSize(1);
    }

    @Test
    void genericReviewCanBeApprovedWithoutRefund() {
        ApprovalTicketView ticket = approvalReviewService.createReview(new ApprovalReviewRequest(
                "trace-generic-2", "call-generic-2", "TOOL_TIMEOUT",
                null, "refund.apply", "Tool timed out before refund creation"));

        ResponseEntity<ApprovalTicketView> response = decide(
                ticket.getTicketNo(), new ApprovalDecisionRequest("APPROVE", "Reviewed"), "APPROVER", "approver");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo("APPROVED");
        assertThat(response.getBody().getRefundStatus()).isNull();
        assertThat(response.getBody().getApproverUsername()).isEqualTo("approver");
    }

    @Test
    void concurrentGenericReviewCreationShouldStayUnique() throws Exception {
        ApprovalReviewRequest request = new ApprovalReviewRequest(
                "trace-generic-3", "call-generic-3", "TOOL_FAILED",
                null, "refund.apply", "Concurrent review creation");
        List<Callable<ApprovalTicketView>> tasks = List.of(
                () -> approvalReviewService.createReview(request),
                () -> approvalReviewService.createReview(request)
        );
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<ApprovalTicketView> results = executor.invokeAll(tasks).stream()
                    .map(future -> {
                        try {
                            return future.get();
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    })
                    .toList();
            assertThat(results.get(0).getTicketNo()).isEqualTo(results.get(1).getTicketNo());
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM approval_tickets", Integer.class))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }
    private RefundApplicationResponse createPendingApplication() {
        return refundApplicationService.apply(new RefundApplicationRequest(
                "AF-DEMO-10001", "SEVEN_DAY_NO_REASON", "approval-test-request"));
    }

    private String decideSafely(String ticketNo, String decision) {
        try {
            approvalTicketService.decide(ticketNo,
                    new ApprovalDecisionRequest(decision, "Concurrent test"), "approver");
            return "SUCCESS";
        } catch (ApprovalStateConflictException exception) {
            return "CONFLICT";
        }
    }

    private ResponseEntity<ApprovalTicketView> decide(
            String ticketNo,
            ApprovalDecisionRequest request,
            String role,
            String username
    ) {
        return restTemplate.exchange("/api/approval-tickets/" + ticketNo + "/decision",
                HttpMethod.POST, new HttpEntity<>(request, authorizedHeaders(role, username)), ApprovalTicketView.class);
    }

    private ResponseEntity<String> decideForError(
            String ticketNo,
            ApprovalDecisionRequest request,
            String role,
            String username
    ) {
        return restTemplate.exchange("/api/approval-tickets/" + ticketNo + "/decision",
                HttpMethod.POST, new HttpEntity<>(request, authorizedHeaders(role, username)), String.class);
    }

    private HttpHeaders authorizedHeaders(String role, String username) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject(username)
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
}
