package com.actionflow.core.trace.mapper;

import com.actionflow.core.trace.dto.response.AuditToolCallView;
import com.actionflow.core.trace.dto.response.NotificationDeliveryView;
import com.actionflow.core.trace.dto.response.OutboxEventView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 工具审计与 Outbox 的只读排障查询。 */
@Mapper
public interface TraceQueryMapper {

    /** 按精确 traceId 查询公开审计字段，错误信息最多返回 300 字。 */
    @Select("""
            SELECT trace_id, thread_id, tool_call_id, tool_name, status,
                   left(error_message, 300) AS error_message, latency_ms, created_at
            FROM audit_tool_calls
            WHERE trace_id = #{traceId}
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<AuditToolCallView> findToolCalls(@Param("traceId") String traceId, @Param("limit") int limit);

    /** 按业务编号或最近记录查询 Outbox，不读取 payload。 */
    @Select("""
            SELECT id, dedupe_key, event_type, aggregate_type, aggregate_id,
                   status, attempts, next_attempt_at, created_at, delivered_at,
                   left(last_error, 300) AS last_error
            FROM outbox_events
            WHERE (#{aggregateId,jdbcType=VARCHAR} IS NULL OR aggregate_id = #{aggregateId,jdbcType=VARCHAR})
            ORDER BY id DESC
            LIMIT #{limit}
            """)
    List<OutboxEventView> findOutboxEvents(@Param("aggregateId") String aggregateId, @Param("limit") int limit);

    /** 只查询同一批事件的内部通知记录，避免带出其他事件的投递信息。 */
    @Select("""
            WITH selected_events AS (
                SELECT id
                FROM outbox_events
                WHERE (#{aggregateId,jdbcType=VARCHAR} IS NULL OR aggregate_id = #{aggregateId,jdbcType=VARCHAR})
                ORDER BY id DESC
                LIMIT #{limit}
            )
            SELECT d.id, d.event_id, d.channel, d.title, d.created_at
            FROM notification_deliveries d
            JOIN selected_events e ON e.id = d.event_id
            ORDER BY d.created_at DESC, d.id DESC
            """)
    List<NotificationDeliveryView> findNotificationDeliveries(
            @Param("aggregateId") String aggregateId,
            @Param("limit") int limit
    );
}