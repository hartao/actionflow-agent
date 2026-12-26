package com.actionflow.core.refund.mapper;

import com.actionflow.core.refund.entity.RefundRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

/** 退款记录数据访问接口。 */
@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecord> {

    /** 按订单主键查询退款记录，并按创建时间和主键倒序排列。 */
    @Select("""
            SELECT id, refund_no, order_id, request_id, amount, reason, status,
                   thread_id, decision_source, version, created_at, updated_at
            FROM refund_records
            WHERE order_id = #{orderId}
            ORDER BY created_at DESC, id DESC
            """)
    List<RefundRecord> findByOrderIdOrderByCreatedAtDesc(@Param("orderId") Long orderId);

    /** 汇总已成功和处理中退款占用的金额，避免重复计算可退额度。 */
    @Select("""
            SELECT COALESCE(SUM(amount), 0)
            FROM refund_records
            WHERE order_id = #{orderId}
              AND status IN ('SUCCEEDED', 'EVALUATING', 'PENDING_APPROVAL', 'APPROVED', 'EXECUTING')
            """)
    BigDecimal sumReservedAmountByOrderId(@Param("orderId") Long orderId);

    /** 在事务内查询并锁定退款记录，供人工审批状态机使用。 */
    @Select("""
            SELECT id, refund_no, order_id, request_id, amount, reason, status,
                   thread_id, decision_source, version, created_at, updated_at
            FROM refund_records
            WHERE id = #{id}
            FOR UPDATE
            """)
    RefundRecord findByIdForUpdate(@Param("id") Long id);

    /** 仅允许待审批退款写入人工决定并递增版本。 */
    @Update("""
            UPDATE refund_records
            SET status = #{status}, decision_source = #{decisionSource},
                version = version + 1, updated_at = now()
            WHERE id = #{id} AND status = 'PENDING_APPROVAL'
            """)
    int updateDecisionByPending(
            @Param("id") Long id,
            @Param("status") String status,
            @Param("decisionSource") String decisionSource
    );
}
