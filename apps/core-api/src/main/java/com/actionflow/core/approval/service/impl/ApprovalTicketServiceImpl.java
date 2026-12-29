package com.actionflow.core.approval.service.impl;

import com.actionflow.core.approval.dto.request.ApprovalDecisionRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;
import com.actionflow.core.approval.entity.ApprovalTicket;
import com.actionflow.core.approval.exception.ApprovalStateConflictException;
import com.actionflow.core.approval.exception.ApprovalTicketNotFoundException;
import com.actionflow.core.approval.exception.UnsupportedApprovalStatusException;
import com.actionflow.core.approval.mapper.ApprovalTicketMapper;
import com.actionflow.core.approval.service.ApprovalTicketService;
import com.actionflow.core.outbox.service.OutboxService;
import com.actionflow.core.refund.entity.RefundRecord;
import com.actionflow.core.refund.mapper.RefundRecordMapper;
import com.actionflow.core.user.entity.SysUser;
import com.actionflow.core.user.mapper.SysUserMapper;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/** 人工审批状态机实现。 */
@Service
public class ApprovalTicketServiceImpl implements ApprovalTicketService {

    private static final Set<String> TICKET_STATUSES =
            Set.of("PENDING", "APPROVED", "REJECTED", "MODIFIED", "CANCELLED");

    private final ApprovalTicketMapper approvalTicketMapper;
    private final OutboxService outboxService;
    private final RefundRecordMapper refundRecordMapper;
    private final SysUserMapper sysUserMapper;

    public ApprovalTicketServiceImpl(
            ApprovalTicketMapper approvalTicketMapper,
            OutboxService outboxService,
            RefundRecordMapper refundRecordMapper,
            SysUserMapper sysUserMapper
    ) {
        this.approvalTicketMapper = approvalTicketMapper;
        this.outboxService = outboxService;
        this.refundRecordMapper = refundRecordMapper;
        this.sysUserMapper = sysUserMapper;
    }

    @Override
    public List<ApprovalTicketView> listByStatus(String status) {
        if (!TICKET_STATUSES.contains(status)) {
            throw new UnsupportedApprovalStatusException();
        }
        return approvalTicketMapper.findViewsByStatus(status);
    }

    @Override
    @Transactional
    public ApprovalTicketView decide(
            String ticketNo,
            ApprovalDecisionRequest request,
            String approverUsername
    ) {
        SysUser approver = sysUserMapper.findByUsername(approverUsername);
        if (approver == null || approver.getStatus() != 1) {
            throw new BadCredentialsException("Approver is not active");
        }
        ApprovalTicket ticket = approvalTicketMapper.findByTicketNoForUpdate(ticketNo);
        if (ticket == null) {
            throw new ApprovalTicketNotFoundException();
        }
        // 锁内再次检查状态，保证第二个并发审批不会覆盖第一个决定。
        if (!"PENDING".equals(ticket.getStatus())) {
            throw new ApprovalStateConflictException();
        }

        boolean approved = "APPROVE".equals(request.decision());
        String ticketStatus = approved ? "APPROVED" : "REJECTED";
        int refundUpdated = 1;
        if (ticket.getRefundId() != null) {
            RefundRecord refund = refundRecordMapper.findByIdForUpdate(ticket.getRefundId());
            if (refund == null || !"PENDING_APPROVAL".equals(refund.getStatus())) {
                throw new ApprovalStateConflictException();
            }
            String refundStatus = approved ? "APPROVED" : "REJECTED";
            refundUpdated = refundRecordMapper.updateDecisionByPending(
                    refund.getId(), refundStatus, "HUMAN");
            refund.setStatus(refundStatus);
            refund.setDecisionSource("HUMAN");
            outboxService.recordRefundStatus(refund);
        }
        int ticketUpdated = approvalTicketMapper.decidePending(
                ticket.getId(), ticketStatus, request.decision(),
                request.decisionReason().trim(), approver.getId());
        if (refundUpdated != 1 || ticketUpdated != 1) {
            throw new ApprovalStateConflictException();
        }
        return approvalTicketMapper.findViewByTicketNo(ticketNo);
    }
}
