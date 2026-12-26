package com.actionflow.core.refund.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 订单退款资格确定性评估响应。 */
public record RefundEligibilityResponse(
        String orderNo,
        String decision,
        String reasonCode,
        BigDecimal orderTotalAmount,
        BigDecimal reservedRefundAmount,
        BigDecimal refundableAmount,
        BigDecimal autoApprovalLimit,
        OffsetDateTime deliveryDeadline
) {
}
