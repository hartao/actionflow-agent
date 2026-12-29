package com.actionflow.core.auth.controller;

import com.actionflow.core.auth.dto.request.LoginRequest;
import com.actionflow.core.auth.dto.response.CurrentUserResponse;
import com.actionflow.core.auth.dto.response.LoginResponse;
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

import static org.assertj.core.api.Assertions.assertThat;

/** 认证与角色授权集成测试。 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"jwt.secret=0123456789abcdef0123456789abcdef0123456789abcdef", "jwt.issuer=actionflow-core-api-test"})
@Sql(scripts = {"classpath:order-schema.sql", "classpath:auth-schema.sql"})
class AuthIntegrationTest {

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @BeforeEach
    void setUpUsers() {
        createUser("viewer", "viewer-password", "Test Viewer", "VIEWER", 1);
    }

    @Test
    void healthShouldRemainPublic() {
        ResponseEntity<String> response = restTemplate.getForEntity("/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void viewerShouldLoginAndQueryOrder() {
        LoginResponse login = loginSuccessfully("viewer", "viewer-password");
        assertThat(login.roles()).containsExactly("VIEWER");
        assertThat(login.tokenType()).isEqualTo("Bearer");
        assertThat(login.expiresIn()).isEqualTo(900);

        ResponseEntity<String> order = getWithToken("/api/orders/AF-DEMO-10001", login.accessToken());
        assertThat(order.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void adminAndApproverShouldQueryOrder() {
        for (String role : List.of("ADMIN", "APPROVER")) {
            String username = role.toLowerCase();
            createUser(username, "role-password", "Test " + role, role, 1);
            LoginResponse login = loginSuccessfully(username, "role-password");

            ResponseEntity<String> order = getWithToken("/api/orders/AF-DEMO-10001", login.accessToken());
            assertThat(order.getStatusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void currentUserShouldReturnAuthenticatedRoles() {
        LoginResponse login = loginSuccessfully("viewer", "viewer-password");

        ResponseEntity<CurrentUserResponse> response = restTemplate.exchange(
                "/api/auth/me", HttpMethod.GET, authorized(login.accessToken()), CurrentUserResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().username()).isEqualTo("viewer");
        assertThat(response.getBody().roles()).containsExactly("VIEWER");
    }

    @Test
    void missingTokenShouldReturnUnauthorized() {
        ResponseEntity<String> response = restTemplate.getForEntity("/api/orders/AF-DEMO-10001", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("\"code\":\"UNAUTHORIZED\"");
    }

    @Test
    void unknownRoleShouldReturnForbidden() {
        String token = createToken("unknown", List.of("UNKNOWN"), Instant.now(), Instant.now().plusSeconds(300));

        ResponseEntity<String> response = getWithToken("/api/orders/AF-DEMO-10001", token);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("\"code\":\"ACCESS_DENIED\"");
    }

    @Test
    void wrongPasswordAndDisabledUserShouldReturnSameError() {
        createUser("disabled", "disabled-password", "Disabled User", "VIEWER", 0);

        ResponseEntity<String> wrongPassword = restTemplate.postForEntity(
                "/api/auth/login", new LoginRequest("viewer", "wrong-password"), String.class);
        ResponseEntity<String> disabled = restTemplate.postForEntity(
                "/api/auth/login", new LoginRequest("disabled", "disabled-password"), String.class);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(disabled.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(disabled.getBody()).isEqualTo(wrongPassword.getBody());
        assertThat(wrongPassword.getBody()).contains("\"code\":\"INVALID_CREDENTIALS\"");
    }

    @Test
    void tamperedAndExpiredTokensShouldReturnUnauthorized() {
        LoginResponse login = loginSuccessfully("viewer", "viewer-password");
        String token = login.accessToken();
        // 修改签名首字符，确保签名字节真的变化；末字符可能只改变 Base64URL 填充位。
        int signatureStart = token.lastIndexOf('.') + 1;
        char replacement = token.charAt(signatureStart) == 'a' ? 'b' : 'a';
        String tampered = token.substring(0, signatureStart) + replacement + token.substring(signatureStart + 1);
        Instant now = Instant.now();
        String expired = createToken("viewer", List.of("VIEWER"), now.minusSeconds(120), now.minusSeconds(60));

        assertThat(getWithToken("/api/orders/AF-DEMO-10001", tampered).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(getWithToken("/api/orders/AF-DEMO-10001", expired).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void blankCredentialsShouldReturnValidationError() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/auth/login", new LoginRequest("", ""), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"code\":\"VALIDATION_ERROR\"");
    }

    @Test
    void oversizedPasswordShouldReturnUnauthorized() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/auth/login", new LoginRequest("viewer", "x".repeat(73)), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("\"code\":\"INVALID_CREDENTIALS\"");
    }
    private LoginResponse loginSuccessfully(String username, String password) {
        ResponseEntity<LoginResponse> response = restTemplate.postForEntity(
                "/api/auth/login", new LoginRequest(username, password), LoginResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().accessToken()).isNotBlank();
        return response.getBody();
    }

    private void createUser(String username, String password, String displayName, String role, int status) {
        jdbcTemplate.update("""
                INSERT INTO sys_user (username, password_hash, display_name, role, status)
                VALUES (?, ?, ?, ?, ?)
                """, username, passwordEncoder.encode(password), displayName, role, status);
    }

    private String createToken(String username, List<String> roles, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("actionflow-core-api-test")
                .subject(username)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("roles", roles)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private ResponseEntity<String> getWithToken(String path, String token) {
        return restTemplate.exchange(path, HttpMethod.GET, authorized(token), String.class);
    }

    private HttpEntity<Void> authorized(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return new HttpEntity<>(headers);
    }
}
