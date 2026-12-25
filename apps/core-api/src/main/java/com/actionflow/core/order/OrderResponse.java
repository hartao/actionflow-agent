package com.actionflow.core.order;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record OrderResponse(
        String orderNo,
        String itemSummary,
        BigDecimal totalAmount,
        String currency,
        String status,
        OffsetDateTime orderedAt
) {
}
