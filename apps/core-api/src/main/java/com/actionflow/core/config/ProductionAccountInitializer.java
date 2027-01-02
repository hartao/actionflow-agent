package com.actionflow.core.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 仅在 bootstrap Profile 下初始化生产账号并关闭一次性上下文。 */
@Component
@Profile("bootstrap")
public class ProductionAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductionAccountInitializer.class);

    private final ProductionAccountService productionAccountService;
    private final ConfigurableApplicationContext applicationContext;
    private final String adminUsername;
    private final String adminPassword;
    private final String serviceUsername;
    private final String servicePassword;

    public ProductionAccountInitializer(
            ProductionAccountService productionAccountService,
            ConfigurableApplicationContext applicationContext,
            @Value("${app.bootstrap-admin.username:}") String adminUsername,
            @Value("${app.bootstrap-admin.password:}") String adminPassword,
            @Value("${app.bootstrap-service.username:}") String serviceUsername,
            @Value("${app.bootstrap-service.password:}") String servicePassword
    ) {
        this.productionAccountService = productionAccountService;
        this.applicationContext = applicationContext;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
        this.serviceUsername = serviceUsername;
        this.servicePassword = servicePassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            productionAccountService.createMissingAccounts(
                    adminUsername, adminPassword, serviceUsername, servicePassword);
            log.info("Production account bootstrap completed; existing accounts were preserved");
        } finally {
            // bootstrap 是一次性命令，账号事务结束后再关闭上下文，不留下第二个常驻 core-api。
            applicationContext.close();
        }
    }
}
