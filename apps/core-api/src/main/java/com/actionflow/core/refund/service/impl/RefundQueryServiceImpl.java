package com.actionflow.core.refund.service.impl;

import com.actionflow.core.order.entity.Order;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.order.mapper.OrderMapper;
import com.actionflow.core.refund.dto.response.OrderRefundsResponse;
import com.actionflow.core.refund.dto.response.RefundProgressResponse;
import com.actionflow.core.refund.entity.RefundRecord;
import com.actionflow.core.refund.mapper.RefundRecordMapper;
import com.actionflow.core.refund.service.RefundQueryService;
import org.springframework.stereotype.Service;

import java.util.List;

/** 退款进度查询用例实现。 */
@Service
public class RefundQueryServiceImpl implements RefundQueryService {

    private final OrderMapper orderMapper;
    private final RefundRecordMapper refundRecordMapper;

    public RefundQueryServiceImpl(OrderMapper orderMapper, RefundRecordMapper refundRecordMapper) {
        this.orderMapper = orderMapper;
        this.refundRecordMapper = refundRecordMapper;
    }

    @Override
    public OrderRefundsResponse getRefunds(String orderNo) {
        Order order = orderMapper.findByOrderNo(orderNo);
        // 先确认订单存在，区分“订单不存在”和“订单存在但没有退款”。
        if (order == null) {
            throw new OrderNotFoundException();
        }
        List<RefundProgressResponse> refunds = refundRecordMapper
                .findByOrderIdOrderByCreatedAtDesc(order.getId())
                .stream()
                .map(this::toResponse)
                .toList();
        return new OrderRefundsResponse(order.getOrderNo(), order.getCurrency(), refunds);
    }

    private RefundProgressResponse toResponse(RefundRecord record) {
        return new RefundProgressResponse(
                record.getRefundNo(),
                record.getAmount(),
                record.getReason(),
                record.getStatus(),
                record.getThreadId(),
                record.getDecisionSource(),
                record.getCreatedAt(),
                record.getUpdatedAt()
        );
    }
}
