package com.actionflow.core.auth.service;

import com.actionflow.core.auth.dto.request.LoginRequest;
import com.actionflow.core.auth.dto.response.LoginResponse;

/** 登录用例接口。 */
public interface AuthService {

    /** 校验登录凭据并返回访问令牌及用户信息。 */
    LoginResponse login(LoginRequest request);
}
