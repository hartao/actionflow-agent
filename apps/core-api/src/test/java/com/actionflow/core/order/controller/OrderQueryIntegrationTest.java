package com.actionflow.core.order.controller;

import com.actionflow.core.order.dto.response.OrderResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(scripts = "classpath:order-schema.sql")
class OrderQueryIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    );

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void shouldReturnOrderByOrderNo() {
        ResponseEntity<OrderResponse> response = restTemplate.getForEntity(
                "/api/orders/AF-DEMO-10001", OrderResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().orderNo()).isEqualTo("AF-DEMO-10001");
        assertThat(response.getBody().itemSummary()).isEqualTo("Demo mechanical keyboard");
        assertThat(response.getBody().totalAmount()).isEqualByComparingTo("199.00");
        assertThat(response.getBody().currency()).isEqualTo("CNY");
        assertThat(response.getBody().status()).isEqualTo("COMPLETED");
        assertThat(response.getBody().orderedAt()).isEqualTo(OffsetDateTime.parse("2026-01-02T03:04:05Z"));
    }

    @Test
    void shouldReturnNotFoundForUnknownOrder() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/orders/AF-UNKNOWN", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("\"code\":\"ORDER_NOT_FOUND\"");
        assertThat(response.getBody()).contains("\"message\":\"Order not found\"");
    }
}
