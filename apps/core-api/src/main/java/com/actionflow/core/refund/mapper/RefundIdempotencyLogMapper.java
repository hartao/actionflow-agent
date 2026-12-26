package com.actionflow.core.refund.mapper;

import com.actionflow.core.refund.entity.RefundIdempotencyLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 退款幂等日志数据访问接口。 */
@Mapper
public interface RefundIdempotencyLogMapper extends BaseMapper<RefundIdempotencyLog> {

    /** 按 requestId 获取事务咨询锁，外层返回整数避免 MyBatis 映射 PostgreSQL void。 */
    @Select("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(#{requestId}, 0))) AS lock_result")
    int lockByRequestId(@Param("requestId") String requestId);

    /** 根据 requestId 查询幂等日志。 */
    @Select("""
            SELECT id, request_id, order_id, request_hash,
                   response_snapshot::text AS response_snapshot, created_at, expires_at
            FROM refund_idempotency_log
            WHERE request_id = #{requestId}
            """)
    RefundIdempotencyLog findByRequestId(@Param("requestId") String requestId);

    /** 插入待完成的幂等日志，响应快照在同事务末尾补齐。 */
    @Insert("""
            INSERT INTO refund_idempotency_log (request_id, order_id, request_hash)
            VALUES (#{requestId}, #{orderId}, #{requestHash})
            """)
    int insertPending(RefundIdempotencyLog log);

    /** 将最终 API 响应以 JSONB 保存，供相同请求重放。 */
    @Update("""
            UPDATE refund_idempotency_log
            SET response_snapshot = CAST(#{responseSnapshot} AS jsonb)
            WHERE request_id = #{requestId}
            """)
    int updateResponseSnapshot(
            @Param("requestId") String requestId,
            @Param("responseSnapshot") String responseSnapshot
    );
}
