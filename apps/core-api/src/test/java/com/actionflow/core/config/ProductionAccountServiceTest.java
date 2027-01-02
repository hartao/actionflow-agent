package com.actionflow.core.config;

import com.actionflow.core.user.entity.SysUser;
import com.actionflow.core.user.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 生产账号初始化参数、角色和防重置测试。 */
@ExtendWith(MockitoExtension.class)
class ProductionAccountServiceTest {

    @Mock
    private SysUserMapper sysUserMapper;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private ProductionAccountService productionAccountService;

    @Test
    void shouldCreateAdminAndServiceAccountsWithDifferentRoles() {
        when(sysUserMapper.findByUsername(anyString())).thenReturn(null);
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-password");

        productionAccountService.createMissingAccounts(
                "prod-admin", "admin-password", "agent-service", "service-password");

        ArgumentCaptor<SysUser> users = ArgumentCaptor.forClass(SysUser.class);
        verify(sysUserMapper, org.mockito.Mockito.times(2)).insert(users.capture());
        assertThat(users.getAllValues()).extracting(SysUser::getRole)
                .containsExactly("ADMIN", "APPROVER");
        assertThat(users.getAllValues()).allSatisfy(user -> {
            assertThat(user.getPasswordHash()).isEqualTo("encoded-password");
            assertThat(user.getStatus()).isEqualTo(1);
        });
    }

    @Test
    void shouldPreserveExistingAccountsAndPasswords() {
        SysUser existing = new SysUser();
        when(sysUserMapper.findByUsername(anyString())).thenReturn(existing);

        productionAccountService.createMissingAccounts(
                "prod-admin", "admin-password", "agent-service", "service-password");

        verify(sysUserMapper, never()).insert(org.mockito.ArgumentMatchers.any(SysUser.class));
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void shouldRejectInvalidAccountsBeforeTouchingDatabase() {
        assertThatThrownBy(() -> productionAccountService.createMissingAccounts(
                "bad", "short", "agent-service", "service-password"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(sysUserMapper);
    }
}
