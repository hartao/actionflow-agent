package com.actionflow.core.outbox.service;

import com.actionflow.core.outbox.entity.OutboxEvent;

/** outbox 事件投递器接口。 */
public interface NotificationDispatcher {

    /** 将事件投递为内部通知记录。 */
    void dispatch(OutboxEvent event);
}
