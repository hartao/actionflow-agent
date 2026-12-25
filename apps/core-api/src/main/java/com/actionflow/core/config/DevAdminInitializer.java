package com.actionflow.core.config;

import com.actionflow.core.user.entity.SysUser;
import com.actionflow.core.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** 仅在 dev 环境初始化本地开发管理员。 */
@Component
@Profile("dev")
public class DevAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevAdminInitializer.class);

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;

    public DevAdminInitializer(
            SysUserMapper sysUserMapper,
            PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap-admin.username:}") String username,
            @Value("${app.bootstrap-admin.password:}") String password
    ) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        // 两项都为空表示跳过；只配置一项则启动失败，避免误以为管理员已创建。
        if (username.isBlank() && password.isBlank()) {
            return;
        }
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Both APP_BOOTSTRAP_ADMIN_USERNAME and APP_BOOTSTRAP_ADMIN_PASSWORD are required");
        }
        if (!username.matches("[A-Za-z0-9_.-]{3,64}")) {
            throw new IllegalStateException("Bootstrap admin username must be 3-64 safe characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Bootstrap admin password must be 12-72 UTF-8 bytes");
        }
        SysUser user = sysUserMapper.findByUsername(username);
        if (user == null) {
            user = new SysUser();
            user.setUsername(username);
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName("Local Development Admin");
        user.setRole("ADMIN");
        user.setStatus(1);
        if (user.getId() == null) {
            sysUserMapper.insert(user);
        } else {
            sysUserMapper.updateById(user);
        }
        log.info("Local development admin '{}' initialized", username);
    }
}
