package com.actionflow.core.refund.service;

import com.actionflow.core.refund.dto.request.RefundApplicationRequest;
import com.actionflow.core.refund.dto.response.RefundApplicationResponse;

/** 退款申请用例接口。 */
public interface RefundApplicationService {

    /** 按 ID-Only 请求创建或重放退款申请结果。 */
    RefundApplicationResponse apply(RefundApplicationRequest request);
}
