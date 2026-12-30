package com.actionflow.core.trace.dto.response;

import java.util.List;

/** 同一批 Outbox 事件及其内部通知投递记录。 */
public record OutboxTraceResponse(
        List<OutboxEventView> events,
        List<NotificationDeliveryView> deliveries
) {
}