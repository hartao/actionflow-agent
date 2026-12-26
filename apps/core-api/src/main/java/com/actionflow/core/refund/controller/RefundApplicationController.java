package com.actionflow.core.refund.controller;

import com.actionflow.core.refund.dto.request.RefundApplicationRequest;
import com.actionflow.core.refund.dto.response.RefundApplicationResponse;
import com.actionflow.core.refund.service.RefundApplicationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 退款申请接口。 */
@RestController
class RefundApplicationController {

    private final RefundApplicationService refundApplicationService;

    RefundApplicationController(RefundApplicationService refundApplicationService) {
        this.refundApplicationService = refundApplicationService;
    }

    /** 按 ID-Only 请求提交退款申请，相同 requestId 重放原处理结果。 */
    @PostMapping("/api/refunds")
    RefundApplicationResponse apply(@Valid @RequestBody RefundApplicationRequest request) {
        return refundApplicationService.apply(request);
    }
}
