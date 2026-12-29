package com.actionflow.core.outbox.service.impl;

import com.actionflow.core.approval.dto.request.ApprovalDecisionRequest;
import com.actionflow.core.approval.service.ApprovalTicketService;
import com.actionflow.core.outbox.entity.OutboxEvent;
import com.actionflow.core.outbox.mapper.NotificationDeliveryMapper;
import com.actionflow.core.outbox.mapper.OutboxEventMapper;
import com.actionflow.core.outbox.service.OutboxService;
import com.actionflow.core.refund.dto.request.RefundApplicationRequest;
import com.actionflow.core.refund.dto.response.RefundApplicationResponse;
import com.actionflow.core.refund.service.RefundApplicationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/** outbox 事务、重试、幂等与并发集成测试。 */
@Testcontainers
@SpringBootTest(properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test", "outbox.enabled=true", "outbox.poll-delay-ms=60000"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:refund-schema.sql", "classpath:auth-schema.sql", "classpath:approval-schema.sql", "classpath:outbox-schema.sql"})
class OutboxIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    );

    @Autowired
    private RefundApplicationService refundApplicationService;

    @Autowired
    private ApprovalTicketService approvalTicketService;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private NotificationDeliveryMapper notificationDeliveryMapper;

    @Autowired
    private OutboxProcessor outboxProcessor;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoSpyBean
    private DatabaseNotificationDispatcher notificationDispatcher;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("UPDATE orders SET total_amount = 600.00, ordered_at = now() - interval '10 days', delivered_at = now() - interval '5 days'");
        jdbcTemplate.update("""
                INSERT INTO sys_user (username, password_hash, display_name, role, status)
                VALUES ('outbox-approver', ?, 'Outbox Approver', 'APPROVER', 1)
                """, passwordEncoder.encode("outbox-password"));
    }

    @Test
    void applicationShouldCreateEventAndDeliverIdempotently() {
        RefundApplicationResponse application = createPendingApplication();
        String dedupeKey = "refund:" + application.refundNo() + ":PENDING_APPROVAL";
        assertThat(outboxEventMapper.findByDedupeKey(dedupeKey)).isNotNull();

        outboxProcessor.processBatch();
        outboxProcessor.processBatch();

        OutboxEvent event = outboxEventMapper.findByDedupeKey(dedupeKey);
        assertThat(event.getStatus()).isEqualTo("DELIVERED");
        assertThat(notificationDeliveryMapper.countByEventId(event.getId())).isEqualTo(1);
    }

    @Test
    void approvalShouldCreateHumanDecisionEvent() {
        RefundApplicationResponse application = createPendingApplication();
        approvalTicketService.decide(application.approvalTicketNo(),
                new ApprovalDecisionRequest("APPROVE", "Outbox approval"), "outbox-approver");
        String dedupeKey = "refund:" + application.refundNo() + ":APPROVED";

        outboxProcessor.processBatch();
        outboxProcessor.processBatch();

        OutboxEvent event = outboxEventMapper.findByDedupeKey(dedupeKey);
        assertThat(event).isNotNull();
        assertThat(event.getStatus()).isEqualTo("DELIVERED");
        assertThat(notificationDeliveryMapper.countByEventId(event.getId())).isEqualTo(1);
        assertThat(event.getPayload()).contains("HUMAN");
    }

    @Test
    void failedDeliveryShouldRetryWithoutDuplicateNotification() {
        OutboxEvent event = insertEvent("test:fail-once", "FAIL_ONCE");
        doThrow(new IllegalStateException("simulated delivery failure"))
                .doCallRealMethod().when(notificationDispatcher).dispatch(any());

        outboxProcessor.processBatch();
        OutboxEvent failed = outboxEventMapper.findByDedupeKey("test:fail-once");
        assertThat(failed.getStatus()).isEqualTo("FAILED");
        assertThat(failed.getAttempts()).isEqualTo(1);
        jdbcTemplate.update("UPDATE outbox_events SET next_attempt_at = now() - interval '1 second' WHERE id = ?", event.getId());
        outboxProcessor.processBatch();
        OutboxEvent delivered = outboxEventMapper.findByDedupeKey("test:fail-once");
        assertThat(delivered.getStatus()).isEqualTo("DELIVERED");
        assertThat(notificationDeliveryMapper.countByEventId(delivered.getId())).isEqualTo(1);
    }

    @Test
    void concurrentProcessorsShouldDeliverOnlyOnce() throws Exception {
        insertEvent("test:concurrent", "CONCURRENT_TEST");
        List<Callable<Void>> tasks = List.of(
                () -> {
                    outboxProcessor.processBatch();
                    return null;
                },
                () -> {
                    outboxProcessor.processBatch();
                    return null;
                }
        );
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            executor.invokeAll(tasks);
        } finally {
            executor.shutdownNow();
        }
        OutboxEvent event = outboxEventMapper.findByDedupeKey("test:concurrent");
        assertThat(event.getStatus()).isEqualTo("DELIVERED");
        assertThat(notificationDeliveryMapper.countByEventId(event.getId())).isEqualTo(1);
    }

    @Test
    void outboxInsertFailureShouldRollbackRefund() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_outbox_insert() RETURNS trigger AS $$
                BEGIN
                    RAISE EXCEPTION 'simulated outbox insert failure';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER trg_fail_outbox_insert
                BEFORE INSERT ON outbox_events
                FOR EACH ROW EXECUTE FUNCTION fail_outbox_insert()
                """);
        try {
            assertThatThrownBy(() -> createPendingApplication())
                    .hasMessageContaining("simulated outbox insert failure");
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_fail_outbox_insert ON outbox_events");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_outbox_insert()");
        }
        assertThat(count("refund_records")).isZero();
        assertThat(count("refund_idempotency_log")).isZero();
        assertThat(count("outbox_events")).isZero();
    }

    private RefundApplicationResponse createPendingApplication() {
        return refundApplicationService.apply(new RefundApplicationRequest(
                "AF-DEMO-10001", "SEVEN_DAY_NO_REASON", "outbox-test-request"));
    }

    private OutboxEvent insertEvent(String dedupeKey, String eventType) {
        OutboxEvent event = new OutboxEvent();
        event.setDedupeKey(dedupeKey);
        event.setEventType(eventType);
        event.setAggregateType("TEST");
        event.setAggregateId("1");
        event.setPayload("{\"demo\":true}");
        outboxEventMapper.insertIgnore(event);
        return outboxEventMapper.findByDedupeKey(dedupeKey);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
