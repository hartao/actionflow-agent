package com.actionflow.core.order.service;

import com.actionflow.core.order.dto.response.OrderResponse;

public interface OrderQueryService {

    OrderResponse getOrder(String orderNo);
}
