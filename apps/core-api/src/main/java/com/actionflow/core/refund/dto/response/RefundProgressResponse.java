package com.actionflow.core.refund.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 单笔退款进度响应。 */
public record RefundProgressResponse(
        String refundNo,
        BigDecimal amount,
        String reason,
        String status,
        String threadId,
        String decisionSource,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
