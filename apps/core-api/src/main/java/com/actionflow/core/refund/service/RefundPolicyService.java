package com.actionflow.core.refund.service;

import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;

/** 退款资格确定性评估用例接口。 */
public interface RefundPolicyService {

    /** 根据订单、签收时间和已占用退款额度评估退款资格。 */
    RefundEligibilityResponse evaluate(String orderNo);

    /** 在事务内锁定订单行并重新评估，供退款申请防止并发超额。 */
    RefundEligibilityResponse evaluateForUpdate(String orderNo);
}
