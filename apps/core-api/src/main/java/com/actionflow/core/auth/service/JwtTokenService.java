package com.actionflow.core.auth.service;

import com.actionflow.core.user.entity.SysUser;

/** JWT 签发服务接口。 */
public interface JwtTokenService {

    /** 根据数据库用户信息签发访问令牌。 */
    String generateToken(SysUser user);

    /** 返回访问令牌的有效秒数。 */
    long getExpiresInSeconds();
}
