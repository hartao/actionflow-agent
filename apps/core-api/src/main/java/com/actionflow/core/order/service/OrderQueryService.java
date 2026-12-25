package com.actionflow.core.order.service;

import com.actionflow.core.order.dto.response.OrderResponse;

/** 订单查询用例接口。 */
public interface OrderQueryService {

    /** 根据订单号查询订单，不存在时抛出订单不存在异常。 */
    OrderResponse getOrder(String orderNo);
}
