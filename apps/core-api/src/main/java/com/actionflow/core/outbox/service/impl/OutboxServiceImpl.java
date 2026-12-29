package com.actionflow.core.outbox.service.impl;

import com.actionflow.core.outbox.entity.OutboxEvent;
import com.actionflow.core.outbox.mapper.OutboxEventMapper;
import com.actionflow.core.outbox.service.OutboxService;
import com.actionflow.core.refund.entity.RefundRecord;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/** 在退款业务事务内写入状态变更事件。 */
@Service
public class OutboxServiceImpl implements OutboxService {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectMapper objectMapper;

    public OutboxServiceImpl(OutboxEventMapper outboxEventMapper, ObjectMapper objectMapper) {
        this.outboxEventMapper = outboxEventMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public void recordRefundStatus(RefundRecord record) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("refundNo", record.getRefundNo());
        payload.put("orderId", record.getOrderId());
        payload.put("amount", record.getAmount());
        payload.put("status", record.getStatus());
        payload.put("decisionSource", record.getDecisionSource());
        payload.put("version", record.getVersion());
        OutboxEvent event = new OutboxEvent();
        // 同一退款单同一状态只记录一次，重试和重复申请不会重复产生事件。
        event.setDedupeKey("refund:" + record.getRefundNo() + ":" + record.getStatus());
        event.setEventType("REFUND_STATUS_CHANGED");
        event.setAggregateType("REFUND");
        event.setAggregateId(record.getRefundNo());
        event.setPayload(toJson(payload));
        outboxEventMapper.insertIgnore(event);
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize outbox payload", exception);
        }
    }
}
