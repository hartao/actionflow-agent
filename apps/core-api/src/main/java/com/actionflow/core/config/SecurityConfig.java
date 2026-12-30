package com.actionflow.core.config;

import com.actionflow.core.common.security.SecurityErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/** 配置无状态认证、公开路径和角色访问规则。 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            SecurityErrorHandler securityErrorHandler
    ) throws Exception {
        return http
                // 仅 Bearer Token、无 Cookie 会话时关闭 CSRF；改为 Cookie 认证后必须重新评估。
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler))
                .authorizeHttpRequests(requests -> requests
                        // 静态页面可公开读取，但所有业务 API 仍按下面的规则鉴权。
                        .requestMatchers("/", "/index.html", "/app.js", "/styles.css", "/favicon.svg").permitAll()
                        .requestMatchers("/health", "/api/auth/login").permitAll()
                        // VIEWER 保持只读，退款申请只允许 ADMIN/APPROVER。
                        .requestMatchers(HttpMethod.POST, "/api/refunds").hasAnyRole("ADMIN", "APPROVER")
                        .requestMatchers("/api/approval-tickets/**").hasAnyRole("ADMIN", "APPROVER")
                        .requestMatchers("/api/traces/**").hasAnyRole("ADMIN", "APPROVER")
                        // Harness 退款属于写操作，VIEWER 即使直接请求也必须 403。
                        .requestMatchers(HttpMethod.POST, "/api/agent/guarded-refunds/apply").hasAnyRole("ADMIN", "APPROVER")
                        .requestMatchers("/api/agent/**").hasAnyRole("ADMIN", "APPROVER", "VIEWER")
                        // 只接受明确的三类业务角色，其他角色即使令牌有效也会得到 403。
                        .requestMatchers("/api/orders/**").hasAnyRole("ADMIN", "APPROVER", "VIEWER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
