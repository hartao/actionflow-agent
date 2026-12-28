package com.actionflow.core.approval.mapper;

import com.actionflow.core.approval.dto.response.ApprovalTicketView;
import com.actionflow.core.approval.entity.ApprovalTicket;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 审批工单数据访问接口。 */
@Mapper
public interface ApprovalTicketMapper extends BaseMapper<ApprovalTicket> {

    /** 新增待审批工单，建议载荷以 JSONB 保存。 */
    @Insert("""
            INSERT INTO approval_tickets (ticket_no, refund_id, thread_id, status, proposed_payload)
            VALUES (#{ticketNo}, #{refundId}, #{threadId}, 'PENDING', CAST(#{proposedPayload} AS jsonb))
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertPending(ApprovalTicket ticket);

    /** 新增或忽略同 ticket_no 的通用复核工单，避免重复创建。 */
    @Insert("""
            INSERT INTO approval_tickets (ticket_no, thread_id, status, proposed_payload)
            VALUES (#{ticketNo}, #{traceId}, 'PENDING', CAST(#{proposedPayload} AS jsonb))
            ON CONFLICT (ticket_no) DO NOTHING
            """)
    int insertGenericReview(
            @Param("ticketNo") String ticketNo,
            @Param("traceId") String traceId,
            @Param("proposedPayload") String proposedPayload
    );
    /** 根据工单号查询工单。 */
    @Select("""
            SELECT id, ticket_no, refund_id, thread_id, status,
                   proposed_payload::text AS proposed_payload, final_payload::text AS final_payload,
                   decision, decision_reason, approver_id, created_at, decided_at
            FROM approval_tickets
            WHERE ticket_no = #{ticketNo}
            """)
    ApprovalTicket findByTicketNo(@Param("ticketNo") String ticketNo);

    /** 在事务内查询并锁定工单，防止重复或并发审批。 */
    @Select("""
            SELECT id, ticket_no, refund_id, thread_id, status,
                   proposed_payload::text AS proposed_payload, final_payload::text AS final_payload,
                   decision, decision_reason, approver_id, created_at, decided_at
            FROM approval_tickets
            WHERE ticket_no = #{ticketNo}
            FOR UPDATE
            """)
    ApprovalTicket findByTicketNoForUpdate(@Param("ticketNo") String ticketNo);

    /** 仅允许待审批工单写入审批结果。 */
    @Update("""
            UPDATE approval_tickets
            SET status = #{ticketStatus}, final_payload = proposed_payload,
                decision = #{decision}, decision_reason = #{decisionReason},
                approver_id = #{approverId}, decided_at = now()
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int decidePending(
            @Param("id") Long id,
            @Param("ticketStatus") String ticketStatus,
            @Param("decision") String decision,
            @Param("decisionReason") String decisionReason,
            @Param("approverId") Long approverId
    );

    /** 根据工单号查询工单、退款和审批人信息。 */
    @Select("""
            SELECT t.ticket_no, r.refund_no, o.order_no, r.amount,
                   t.status, r.status AS refund_status,
                   t.proposed_payload::text AS proposed_payload,
                   t.final_payload::text AS final_payload,
                   t.decision, t.decision_reason, u.username AS approver_username,
                   t.created_at, t.decided_at
            FROM approval_tickets t
            LEFT JOIN refund_records r ON r.id = t.refund_id
            LEFT JOIN orders o ON o.id = r.order_id
            LEFT JOIN sys_user u ON u.id = t.approver_id
            WHERE t.ticket_no = #{ticketNo}
            """)
    ApprovalTicketView findViewByTicketNo(@Param("ticketNo") String ticketNo);

    /** 按状态查询审批工单，并按创建时间和主键倒序排列。 */
    @Select("""
            SELECT t.ticket_no, r.refund_no, o.order_no, r.amount,
                   t.status, r.status AS refund_status,
                   t.proposed_payload::text AS proposed_payload,
                   t.final_payload::text AS final_payload,
                   t.decision, t.decision_reason, u.username AS approver_username,
                   t.created_at, t.decided_at
            FROM approval_tickets t
            LEFT JOIN refund_records r ON r.id = t.refund_id
            LEFT JOIN orders o ON o.id = r.order_id
            LEFT JOIN sys_user u ON u.id = t.approver_id
            WHERE t.status = #{status}
            ORDER BY t.created_at DESC, t.id DESC
            """)
    List<ApprovalTicketView> findViewsByStatus(@Param("status") String status);
}
