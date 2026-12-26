package com.actionflow.core.refund.dto.response;

import java.math.BigDecimal;

/** 退款申请确定性处理结果。 */
public record RefundApplicationResponse(
        String refundNo,
        String orderNo,
        String status,
        String decision,
        String policyReasonCode,
        String requestReasonCode,
        BigDecimal amount,
        String approvalTicketNo
) {
}
