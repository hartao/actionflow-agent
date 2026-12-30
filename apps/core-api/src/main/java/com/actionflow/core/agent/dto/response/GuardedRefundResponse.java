package com.actionflow.core.agent.dto.response;

import java.util.Map;

/** Harness 退款处理结果，包含真实退款、人工降级和追踪标识。 */
public record GuardedRefundResponse(
        String status,
        String decision,
        String reasonCode,
        Map<String, Object> refund,
        String approvalTicketNo,
        String traceId,
        String toolCallId,
        Integer attempts
) {
}