package com.actionflow.core.refund.service;

import com.actionflow.core.refund.dto.response.OrderRefundsResponse;

/** 退款进度查询用例接口。 */
public interface RefundQueryService {

    /** 查询指定订单的退款进度，订单不存在时抛出订单不存在异常。 */
    OrderRefundsResponse getRefunds(String orderNo);
}
