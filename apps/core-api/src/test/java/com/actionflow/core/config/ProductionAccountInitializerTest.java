package com.actionflow.core.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.ConfigurableApplicationContext;

import static org.mockito.Mockito.verify;

/** 一次性生产账号启动器完成后的上下文关闭测试。 */
@ExtendWith(MockitoExtension.class)
class ProductionAccountInitializerTest {

    @Mock
    private ProductionAccountService productionAccountService;

    @Mock
    private ConfigurableApplicationContext applicationContext;

    @Mock
    private ApplicationArguments applicationArguments;

    @Test
    void shouldInitializeAccountsAndCloseBootstrapContext() {
        ProductionAccountInitializer initializer = new ProductionAccountInitializer(
                productionAccountService, applicationContext,
                "prod-admin", "admin-password", "agent-service", "service-password");

        initializer.run(applicationArguments);

        verify(productionAccountService).createMissingAccounts(
                "prod-admin", "admin-password", "agent-service", "service-password");
        verify(applicationContext).close();
    }
}
