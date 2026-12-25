package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.response.OrderRefundsResponse;
import com.actionflow.core.refund.service.RefundQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 退款进度查询接口。 */
@RestController
class RefundController {

    private final RefundQueryService refundQueryService;

    RefundController(RefundQueryService refundQueryService) {
        this.refundQueryService = refundQueryService;
    }

    /** 查询指定订单的退款进度，无退款时返回空列表。 */
    @GetMapping("/api/orders/{orderNo}/refunds")
    OrderRefundsResponse getRefunds(@PathVariable String orderNo) {
        return refundQueryService.getRefunds(orderNo);
    }
}
