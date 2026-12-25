package com.actionflow.core.auth.dto.response;

import java.util.List;

/** 当前认证用户响应。 */
public record CurrentUserResponse(String username, List<String> roles) {
}
