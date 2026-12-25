package com.actionflow.core.order.service.impl;

import com.actionflow.core.order.dto.response.OrderResponse;
import com.actionflow.core.order.entity.Order;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.order.mapper.OrderMapper;
import com.actionflow.core.order.service.OrderQueryService;
import org.springframework.stereotype.Service;

@Service
public class OrderQueryServiceImpl implements OrderQueryService {

    private final OrderMapper orderMapper;

    public OrderQueryServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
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
