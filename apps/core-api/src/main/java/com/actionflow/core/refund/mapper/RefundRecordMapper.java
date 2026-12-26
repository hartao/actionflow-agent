package com.actionflow.core.refund.mapper;

import com.actionflow.core.refund.entity.RefundRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
