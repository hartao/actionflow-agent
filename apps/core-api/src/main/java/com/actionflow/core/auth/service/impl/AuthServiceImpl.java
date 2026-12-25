package com.actionflow.core.auth.service.impl;

import com.actionflow.core.auth.dto.request.LoginRequest;
import com.actionflow.core.auth.dto.response.LoginResponse;
import com.actionflow.core.auth.service.AuthService;
import com.actionflow.core.auth.service.JwtTokenService;
import com.actionflow.core.user.entity.SysUser;
import com.actionflow.core.user.mapper.SysUserMapper;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** 用户密码校验与登录用例实现。 */
@Service
public class AuthServiceImpl implements AuthService {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final String dummyPasswordHash;

    public AuthServiceImpl(
            SysUserMapper sysUserMapper,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService
    ) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    @Override
    public LoginResponse login(LoginRequest request) {
        // BCrypt 最多处理 72 个 UTF-8 字节，提前拒绝可避免底层编码器异常。
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadCredentialsException("Invalid credentials");
        }
        String username = request.username().trim();
        SysUser user = sysUserMapper.findByUsername(username);
        if (user == null) {
            // 未知用户也执行一次 BCrypt，降低通过响应时间猜测账号是否存在的可能。
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            throw new BadCredentialsException("Invalid credentials");
        }
        boolean passwordMatches = passwordEncoder.matches(request.password(), user.getPasswordHash());
        // 密码错误和账号禁用使用同一失败结果，不向调用方泄露账号状态。
        if (!passwordMatches || user.getStatus() != 1) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return new LoginResponse(
                jwtTokenService.generateToken(user),
                "Bearer",
                jwtTokenService.getExpiresInSeconds(),
                user.getUsername(),
                user.getDisplayName(),
                List.of(user.getRole())
        );
    }
}
