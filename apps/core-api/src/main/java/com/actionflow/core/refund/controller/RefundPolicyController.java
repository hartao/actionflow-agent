package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;
import com.actionflow.core.refund.service.RefundPolicyService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 退款资格确定性评估接口。 */
@RestController
class RefundPolicyController {

    private final RefundPolicyService refundPolicyService;

    RefundPolicyController(RefundPolicyService refundPolicyService) {
        this.refundPolicyService = refundPolicyService;
    }

    /** 评估订单退款资格，只读计算，不创建或执行退款。 */
    @GetMapping("/api/orders/{orderNo}/refund-eligibility")
    RefundEligibilityResponse evaluate(@PathVariable String orderNo) {
        return refundPolicyService.evaluate(orderNo);
    }
}
