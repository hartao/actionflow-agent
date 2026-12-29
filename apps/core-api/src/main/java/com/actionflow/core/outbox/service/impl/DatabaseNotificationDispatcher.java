package com.actionflow.core.outbox.service.impl;

import com.actionflow.core.outbox.entity.NotificationDelivery;
import com.actionflow.core.outbox.entity.OutboxEvent;
import com.actionflow.core.outbox.mapper.NotificationDeliveryMapper;
import com.actionflow.core.outbox.service.NotificationDispatcher;
import org.springframework.stereotype.Component;

/** 将事件写入内部通知表，event_id 唯一保证重复投递幂等。 */
@Component
public class DatabaseNotificationDispatcher implements NotificationDispatcher {

    private final NotificationDeliveryMapper notificationDeliveryMapper;

    public DatabaseNotificationDispatcher(NotificationDeliveryMapper notificationDeliveryMapper) {
        this.notificationDeliveryMapper = notificationDeliveryMapper;
    }

    @Override
    public void dispatch(OutboxEvent event) {
        NotificationDelivery delivery = new NotificationDelivery();
        delivery.setEventId(event.getId());
        delivery.setChannel("INTERNAL");
        delivery.setRecipient("approver");
        delivery.setTitle("Refund status changed");
        delivery.setContent(event.getPayload());
        notificationDeliveryMapper.insertIgnore(delivery);
    }
}
