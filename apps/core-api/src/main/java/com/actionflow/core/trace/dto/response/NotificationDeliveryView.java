package com.actionflow.core.trace.dto.response;

import java.time.OffsetDateTime;

/** 内部通知投递只读视图，不暴露收件人或通知正文。 */
public class NotificationDeliveryView {

    private Long id;
    private Long eventId;
    private String channel;
    private String title;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}