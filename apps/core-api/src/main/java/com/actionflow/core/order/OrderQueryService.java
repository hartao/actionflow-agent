package com.actionflow.core.order;

import org.springframework.stereotype.Service;

@Service
public class OrderQueryService {

    private final OrderMapper orderMapper;

    public OrderQueryService(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    public OrderResponse getOrder(String orderNo) {
        Order order = orderMapper.findByOrderNo(orderNo);
        if (order == null) {
            throw new OrderNotFoundException();
        }
        return new OrderResponse(
                order.getOrderNo(),
                order.getItemSummary(),
                order.getTotalAmount(),
                order.getCurrency(),
                order.getStatus(),
                order.getOrderedAt()
        );
    }
}
