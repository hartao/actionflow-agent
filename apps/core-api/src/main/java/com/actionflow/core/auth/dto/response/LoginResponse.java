package com.actionflow.core.auth.dto.response;

import java.util.List;

/** 登录成功响应。 */
public record LoginResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String username,
        String displayName,
        List<String> roles
) {
}
