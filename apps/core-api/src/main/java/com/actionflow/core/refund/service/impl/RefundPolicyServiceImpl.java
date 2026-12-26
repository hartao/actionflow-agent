package com.actionflow.core.refund.service.impl;

import com.actionflow.core.config.RefundPolicyProperties;
import com.actionflow.core.order.entity.Order;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.order.mapper.OrderMapper;
import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;
import com.actionflow.core.refund.mapper.RefundRecordMapper;
import com.actionflow.core.refund.service.RefundPolicyService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** 退款资格确定性评估用例实现。 */
@Service
public class RefundPolicyServiceImpl implements RefundPolicyService {

    private final OrderMapper orderMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final RefundPolicyProperties properties;
    private final Clock clock;

    public RefundPolicyServiceImpl(
            OrderMapper orderMapper,
            RefundRecordMapper refundRecordMapper,
            RefundPolicyProperties properties,
            Clock clock
    ) {
        this.orderMapper = orderMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public RefundEligibilityResponse evaluate(String orderNo) {
        return evaluateOrder(orderMapper.findByOrderNo(orderNo));
    }

    @Override
    public RefundEligibilityResponse evaluateForUpdate(String orderNo) {
        return evaluateOrder(orderMapper.findByOrderNoForUpdate(orderNo));
    }

    private RefundEligibilityResponse evaluateOrder(Order order) {
        if (order == null) {
            throw new OrderNotFoundException();
        }
        // 已成功和处理中退款都占用额度，避免把订单总额重复计算为可退金额。
        BigDecimal reserved = refundRecordMapper.sumReservedAmountByOrderId(order.getId());
        BigDecimal refundable = order.getTotalAmount().subtract(reserved).max(BigDecimal.ZERO);
        OffsetDateTime deliveredAt = order.getDeliveredAt();
        Instant deliveryDeadline = deliveredAt == null
                ? null
                : deliveredAt.toInstant().plusSeconds(properties.deliveryWindowDays() * 86400L);
        // 统一转换为 Instant 比较，避免数据库时区偏移影响七天边界。
        Instant now = clock.instant();

        if (!"COMPLETED".equals(order.getStatus())) {
            return response(order, "REJECTED", "ORDER_NOT_COMPLETED", reserved, refundable, deliveryDeadline);
        }
        if (deliveredAt == null) {
            return response(order, "REVIEW_REQUIRED", "DELIVERY_TIME_REQUIRED", reserved, refundable, null);
        }
        if (deliveredAt.toInstant().isBefore(order.getOrderedAt().toInstant())
                || deliveredAt.toInstant().isAfter(now)) {
            return response(order, "REVIEW_REQUIRED", "INVALID_DELIVERY_TIME", reserved, refundable, deliveryDeadline);
        }
        // 截止时刻本身仍包含在七天窗口内，只有明确超过截止时刻才拒绝。
        if (now.isAfter(deliveryDeadline)) {
            return response(order, "REJECTED", "DELIVERY_WINDOW_EXPIRED", reserved, refundable, deliveryDeadline);
        }
        if (!"CNY".equals(order.getCurrency())) {
            return response(order, "REVIEW_REQUIRED", "UNSUPPORTED_CURRENCY", reserved, refundable, deliveryDeadline);
        }
        if (refundable.signum() <= 0) {
            return response(order, "REJECTED", "NO_REFUNDABLE_AMOUNT", reserved, refundable, deliveryDeadline);
        }
        if (refundable.compareTo(properties.autoApprovalLimit()) > 0) {
            return response(order, "REVIEW_REQUIRED", "AMOUNT_LIMIT_EXCEEDED", reserved, refundable, deliveryDeadline);
        }
        return response(order, "ELIGIBLE", "OK", reserved, refundable, deliveryDeadline);
    }

    private RefundEligibilityResponse response(
            Order order,
            String decision,
            String reasonCode,
            BigDecimal reserved,
            BigDecimal refundable,
            Instant deliveryDeadline
    ) {
        return new RefundEligibilityResponse(
                order.getOrderNo(),
                decision,
                reasonCode,
                order.getTotalAmount(),
                reserved,
                refundable,
                properties.autoApprovalLimit(),
                deliveryDeadline == null ? null : OffsetDateTime.ofInstant(deliveryDeadline, ZoneOffset.UTC)
        );
    }
}
