package com.actionflow.core.refund.service.impl;

import com.actionflow.core.config.RefundPolicyProperties;
import com.actionflow.core.order.entity.Order;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.order.mapper.OrderMapper;
import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;
import com.actionflow.core.refund.mapper.RefundRecordMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** 退款资格确定性规则单元测试。 */
@ExtendWith(MockitoExtension.class)
class RefundPolicyServiceImplTest {

    private static final String ORDER_NO = "AF-DEMO-10001";
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-06-15T12:00:00Z");

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private RefundRecordMapper refundRecordMapper;

    @Test
    void shouldBeEligibleWithinDeliveryWindow() {
        RefundEligibilityResponse result = evaluate(order(), BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("ELIGIBLE");
        assertThat(result.reasonCode()).isEqualTo("OK");
        assertThat(result.refundableAmount()).isEqualByComparingTo("199.00");
        assertThat(result.deliveryDeadline()).isEqualTo(NOW.plusDays(2));
    }

    @Test
    void shouldIncludeExactSevenDayDeadline() {
        Order order = order();
        order.setDeliveredAt(NOW.minusDays(7));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("ELIGIBLE");
    }

    @Test
    void shouldRejectAfterSevenDayDeadline() {
        Order order = order();
        order.setDeliveredAt(NOW.minusDays(7).minusSeconds(1));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REJECTED");
        assertThat(result.reasonCode()).isEqualTo("DELIVERY_WINDOW_EXPIRED");
    }

    @Test
    void shouldRequireReviewWhenDeliveryTimeIsMissing() {
        Order order = order();
        order.setDeliveredAt(null);

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reasonCode()).isEqualTo("DELIVERY_TIME_REQUIRED");
        assertThat(result.deliveryDeadline()).isNull();
    }

    @Test
    void shouldRequireReviewWhenDeliveryIsBeforeOrderTime() {
        Order order = order();
        order.setDeliveredAt(order.getOrderedAt().minusSeconds(1));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reasonCode()).isEqualTo("INVALID_DELIVERY_TIME");
    }

    @Test
    void shouldRequireReviewWhenDeliveryIsInFuture() {
        Order order = order();
        order.setDeliveredAt(NOW.plusSeconds(1));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reasonCode()).isEqualTo("INVALID_DELIVERY_TIME");
    }

    @Test
    void shouldIncludeExactAutoApprovalLimit() {
        Order order = order();
        order.setTotalAmount(new BigDecimal("500.00"));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("ELIGIBLE");
    }

    @Test
    void shouldRequireReviewAboveAutoApprovalLimit() {
        Order order = order();
        order.setTotalAmount(new BigDecimal("500.01"));

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reasonCode()).isEqualTo("AMOUNT_LIMIT_EXCEEDED");
    }

    @Test
    void shouldSubtractReservedRefundAmount() {
        RefundEligibilityResponse result = evaluate(order(), new BigDecimal("50.00"));

        assertThat(result.reservedRefundAmount()).isEqualByComparingTo("50.00");
        assertThat(result.refundableAmount()).isEqualByComparingTo("149.00");
        assertThat(result.decision()).isEqualTo("ELIGIBLE");
    }

    @Test
    void shouldRejectWhenNoRefundableAmountRemains() {
        RefundEligibilityResponse result = evaluate(order(), new BigDecimal("199.00"));

        assertThat(result.decision()).isEqualTo("REJECTED");
        assertThat(result.reasonCode()).isEqualTo("NO_REFUNDABLE_AMOUNT");
        assertThat(result.refundableAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void shouldRequireReviewForUnsupportedCurrency() {
        Order order = order();
        order.setCurrency("USD");

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reasonCode()).isEqualTo("UNSUPPORTED_CURRENCY");
    }

    @Test
    void shouldRejectWhenOrderIsNotCompleted() {
        Order order = order();
        order.setStatus("PAID");

        RefundEligibilityResponse result = evaluate(order, BigDecimal.ZERO);

        assertThat(result.decision()).isEqualTo("REJECTED");
        assertThat(result.reasonCode()).isEqualTo("ORDER_NOT_COMPLETED");
    }

    @Test
    void shouldRejectUnknownOrder() {
        when(orderMapper.findByOrderNo(ORDER_NO)).thenReturn(null);

        assertThatThrownBy(() -> service().evaluate(ORDER_NO))
                .isInstanceOf(OrderNotFoundException.class);
    }

    private RefundEligibilityResponse evaluate(Order order, BigDecimal reserved) {
        when(orderMapper.findByOrderNo(ORDER_NO)).thenReturn(order);
        when(refundRecordMapper.sumReservedAmountByOrderId(order.getId())).thenReturn(reserved);
        return service().evaluate(ORDER_NO);
    }

    private RefundPolicyServiceImpl service() {
        return new RefundPolicyServiceImpl(
                orderMapper,
                refundRecordMapper,
                new RefundPolicyProperties(7, new BigDecimal("500.00")),
                Clock.fixed(NOW.toInstant(), ZoneOffset.UTC)
        );
    }

    private Order order() {
        Order order = new Order();
        order.setId(1L);
        order.setOrderNo(ORDER_NO);
        order.setTotalAmount(new BigDecimal("199.00"));
        order.setCurrency("CNY");
        order.setStatus("COMPLETED");
        order.setOrderedAt(NOW.minusDays(10));
        order.setDeliveredAt(NOW.minusDays(5));
        return order;
    }
}
