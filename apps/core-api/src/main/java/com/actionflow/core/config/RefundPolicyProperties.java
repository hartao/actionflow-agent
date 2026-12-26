package com.actionflow.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** 退款确定性政策配置。 */
@ConfigurationProperties(prefix = "refund.policy")
public record RefundPolicyProperties(
        Integer deliveryWindowDays,
        BigDecimal autoApprovalLimit
) {
    public RefundPolicyProperties {
        if (deliveryWindowDays == null || deliveryWindowDays <= 0) {
            throw new IllegalArgumentException("refund.policy.delivery-window-days must be positive");
        }
        if (autoApprovalLimit == null || autoApprovalLimit.signum() <= 0) {
            throw new IllegalArgumentException("refund.policy.auto-approval-limit must be positive");
        }
    }
}
