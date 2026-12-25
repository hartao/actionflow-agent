package com.actionflow.core.refund.dto.response;

import java.util.List;

/** 指定订单的退款进度列表响应。 */
public record OrderRefundsResponse(
        String orderNo,
        String currency,
        List<RefundProgressResponse> refunds
) {
}
