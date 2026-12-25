package com.actionflow.core.order.controller;

import com.actionflow.core.order.dto.response.OrderResponse;
import com.actionflow.core.order.service.OrderQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 订单查询接口。 */
@RestController
@RequestMapping("/api/orders")
class OrderController {

    private final OrderQueryService orderQueryService;

    OrderController(OrderQueryService orderQueryService) {
        this.orderQueryService = orderQueryService;
    }

    /** 根据订单号查询订单信息。 */
    @GetMapping("/{orderNo}")
    OrderResponse getOrder(@PathVariable String orderNo) {
        return orderQueryService.getOrder(orderNo);
    }
}
