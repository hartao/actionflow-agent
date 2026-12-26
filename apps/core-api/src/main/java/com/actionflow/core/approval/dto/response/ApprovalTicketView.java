package com.actionflow.core.approval.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 审批工单及关联退款信息响应。 */
public class ApprovalTicketView {

    private String ticketNo;
    private String refundNo;
    private String orderNo;
    private BigDecimal amount;
    private String status;
    private String refundStatus;
    private String proposedPayload;
    private String finalPayload;
    private String decision;
    private String decisionReason;
    private String approverUsername;
    private OffsetDateTime createdAt;
    private OffsetDateTime decidedAt;

    public String getTicketNo() { return ticketNo; }
    public void setTicketNo(String ticketNo) { this.ticketNo = ticketNo; }
    public String getRefundNo() { return refundNo; }
    public void setRefundNo(String refundNo) { this.refundNo = refundNo; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRefundStatus() { return refundStatus; }
    public void setRefundStatus(String refundStatus) { this.refundStatus = refundStatus; }
    public String getProposedPayload() { return proposedPayload; }
    public void setProposedPayload(String proposedPayload) { this.proposedPayload = proposedPayload; }
    public String getFinalPayload() { return finalPayload; }
    public void setFinalPayload(String finalPayload) { this.finalPayload = finalPayload; }
    public String getDecision() { return decision; }
    public void setDecision(String decision) { this.decision = decision; }
    public String getDecisionReason() { return decisionReason; }
    public void setDecisionReason(String decisionReason) { this.decisionReason = decisionReason; }
    public String getApproverUsername() { return approverUsername; }
    public void setApproverUsername(String approverUsername) { this.approverUsername = approverUsername; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(OffsetDateTime decidedAt) { this.decidedAt = decidedAt; }
}
