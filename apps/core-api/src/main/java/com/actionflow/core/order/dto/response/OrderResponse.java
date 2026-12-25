package com.actionflow.core.order.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 订单查询响应。 */
public record OrderResponse(
        String orderNo,
        String itemSummary,
        BigDecimal totalAmount,
        String currency,
        String status,
        OffsetDateTime orderedAt
) {
}
