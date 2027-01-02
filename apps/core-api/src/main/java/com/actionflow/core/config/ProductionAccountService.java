package com.actionflow.core.config;

import com.actionflow.core.user.entity.SysUser;
import com.actionflow.core.user.mapper.SysUserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/** 生产环境一次性创建管理员与 Agent 服务账号，不覆盖已有账号。 */
@Service
public class ProductionAccountService {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;

    public ProductionAccountService(SysUserMapper sysUserMapper, PasswordEncoder passwordEncoder) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
    }

    /** 先校验全部参数，再在同一事务中创建缺失账号，避免只创建一半。 */
    @Transactional
    public void createMissingAccounts(
            String adminUsername,
            String adminPassword,
            String serviceUsername,
            String servicePassword
    ) {
        validateAccount("admin", adminUsername, adminPassword);
        validateAccount("service", serviceUsername, servicePassword);
        if (adminUsername.equals(serviceUsername)) {
            throw new IllegalArgumentException("Admin and service usernames must be different");
        }
        createIfMissing(adminUsername, adminPassword, "Production Administrator", "ADMIN");
        createIfMissing(serviceUsername, servicePassword, "Agent Engine Service", "APPROVER");
    }

    /** 已有账号直接跳过，防止重启时重置密码或改变角色。 */
    private void createIfMissing(String username, String password, String displayName, String role) {
        if (sysUserMapper.findByUsername(username) != null) {
            return;
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName(displayName);
        user.setRole(role);
        user.setStatus(1);
        sysUserMapper.insert(user);
    }

    private void validateAccount(String type, String username, String password) {
        if (username == null || !username.matches("[A-Za-z0-9_.-]{3,64}")) {
            throw new IllegalArgumentException(type + " username must be 3-64 safe characters");
        }
        if (password == null) {
            throw new IllegalArgumentException(type + " password is required");
        }
        int length = password.getBytes(StandardCharsets.UTF_8).length;
        if (length < 12 || length > 72) {
            throw new IllegalArgumentException(type + " password must be 12-72 UTF-8 bytes");
        }
    }
}
