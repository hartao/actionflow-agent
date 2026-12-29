package com.actionflow.core.outbox.service.impl;

import com.actionflow.core.outbox.entity.OutboxEvent;
import com.actionflow.core.outbox.mapper.OutboxEventMapper;
import com.actionflow.core.outbox.service.NotificationDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/** 小批量投递 outbox 事件，失败保留重试并防止重复通知。 */
@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
public class OutboxProcessor {

    private static final Logger log = LoggerFactory.getLogger(OutboxProcessor.class);

    private final OutboxEventMapper outboxEventMapper;
    private final NotificationDispatcher notificationDispatcher;
    private final int batchSize;
    private final long retryDelaySeconds;

    public OutboxProcessor(
            OutboxEventMapper outboxEventMapper,
            NotificationDispatcher notificationDispatcher,
            @Value("${outbox.batch-size:5}") int batchSize,
            @Value("${outbox.retry-delay-seconds:30}") long retryDelaySeconds
    ) {
        this.outboxEventMapper = outboxEventMapper;
        this.notificationDispatcher = notificationDispatcher;
        this.batchSize = batchSize;
        this.retryDelaySeconds = retryDelaySeconds;
    }

    @Scheduled(fixedDelayString = "${outbox.poll-delay-ms:10000}")
    @Transactional
    public void processBatch() {
        List<OutboxEvent> events = outboxEventMapper.findBatchForDelivery(batchSize);
        for (OutboxEvent event : events) {
            try {
                notificationDispatcher.dispatch(event);
                outboxEventMapper.markDelivered(event.getId());
            } catch (Exception exception) {
                // 投递失败时保留事件，nextAttemptAt 推迟重试，event_id 防止重复通知。
                OffsetDateTime nextAttemptAt = OffsetDateTime.now().plusSeconds(retryDelaySeconds);
                outboxEventMapper.markFailed(event.getId(), exception.getClass().getSimpleName(), nextAttemptAt);
                log.warn("Outbox event {} delivery failed: {}", event.getId(), exception.getClass().getSimpleName());
            }
        }
    }
}
