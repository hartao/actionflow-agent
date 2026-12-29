package com.actionflow.core.outbox.mapper;

import com.actionflow.core.outbox.entity.OutboxEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/** outbox_events 数据访问接口。 */
@Mapper
public interface OutboxEventMapper extends BaseMapper<OutboxEvent> {

    /** 按 dedupe_key 幂等写入事件。 */
    @Insert("""
            INSERT INTO outbox_events (
                dedupe_key, event_type, aggregate_type, aggregate_id, payload, status, next_attempt_at
            ) VALUES (
                #{dedupeKey}, #{eventType}, #{aggregateType}, #{aggregateId},
                CAST(#{payload} AS jsonb), 'NEW', COALESCE(#{nextAttemptAt}, now())
            )
            ON CONFLICT (dedupe_key) DO NOTHING
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertIgnore(OutboxEvent event);

    /** 小批量锁定待投递事件，跳过其他处理器已锁定行。 */
    @Select("""
            SELECT id, dedupe_key, event_type, aggregate_type, aggregate_id,
                   payload::text AS payload, status, attempts, next_attempt_at,
                   created_at, delivered_at, last_error
            FROM outbox_events
            WHERE status IN ('NEW', 'FAILED') AND next_attempt_at <= now()
            ORDER BY id
            LIMIT #{limit}
            FOR UPDATE SKIP LOCKED
            """)
    List<OutboxEvent> findBatchForDelivery(@Param("limit") int limit);

    /** 将事件标记为已投递。 */
    @Update("UPDATE outbox_events SET status = 'DELIVERED', delivered_at = now() WHERE id = #{id}")
    int markDelivered(@Param("id") Long id);

    /** 记录失败次数、错误和下次重试时间。 */
    @Update("""
            UPDATE outbox_events
            SET status = 'FAILED', attempts = attempts + 1,
                last_error = #{lastError}, next_attempt_at = #{nextAttemptAt}
            WHERE id = #{id}
            """)
    int markFailed(
            @Param("id") Long id,
            @Param("lastError") String lastError,
            @Param("nextAttemptAt") OffsetDateTime nextAttemptAt
    );

    /** 根据去重键查询事件。 */
    @Select("""
            SELECT id, dedupe_key, event_type, aggregate_type, aggregate_id,
                   payload::text AS payload, status, attempts, next_attempt_at,
                   created_at, delivered_at, last_error
            FROM outbox_events
            WHERE dedupe_key = #{dedupeKey}
            """)
    OutboxEvent findByDedupeKey(@Param("dedupeKey") String dedupeKey);
}
