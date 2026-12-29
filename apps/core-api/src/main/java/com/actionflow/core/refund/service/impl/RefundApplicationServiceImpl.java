package com.actionflow.core.refund.service.impl;

import com.actionflow.core.approval.entity.ApprovalTicket;
import com.actionflow.core.approval.mapper.ApprovalTicketMapper;
import com.actionflow.core.outbox.service.OutboxService;
import com.actionflow.core.order.entity.Order;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.order.mapper.OrderMapper;
import com.actionflow.core.refund.dto.request.RefundApplicationRequest;
import com.actionflow.core.refund.dto.response.RefundApplicationResponse;
import com.actionflow.core.refund.dto.response.RefundEligibilityResponse;
import com.actionflow.core.refund.entity.RefundIdempotencyLog;
import com.actionflow.core.refund.entity.RefundRecord;
import com.actionflow.core.refund.exception.IdempotencyConflictException;
import com.actionflow.core.refund.exception.IdempotencyInProgressException;
import com.actionflow.core.refund.exception.UnsupportedRefundReasonException;
import com.actionflow.core.refund.mapper.RefundIdempotencyLogMapper;
import com.actionflow.core.refund.mapper.RefundRecordMapper;
import com.actionflow.core.refund.service.RefundApplicationService;
import com.actionflow.core.refund.service.RefundPolicyService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/** 退款申请、事务与幂等处理实现。 */
@Service
public class RefundApplicationServiceImpl implements RefundApplicationService {

    private static final String SUPPORTED_REASON = "SEVEN_DAY_NO_REASON";

    private final ApprovalTicketMapper approvalTicketMapper;
    private final OutboxService outboxService;
    private final OrderMapper orderMapper;
    private final RefundIdempotencyLogMapper idempotencyLogMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final RefundPolicyService refundPolicyService;
    private final ObjectMapper objectMapper;

    public RefundApplicationServiceImpl(
            ApprovalTicketMapper approvalTicketMapper,
            OutboxService outboxService,
            OrderMapper orderMapper,
            RefundIdempotencyLogMapper idempotencyLogMapper,
            RefundRecordMapper refundRecordMapper,
            RefundPolicyService refundPolicyService,
            ObjectMapper objectMapper
    ) {
        this.approvalTicketMapper = approvalTicketMapper;
        this.outboxService = outboxService;
        this.orderMapper = orderMapper;
        this.idempotencyLogMapper = idempotencyLogMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.refundPolicyService = refundPolicyService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public RefundApplicationResponse apply(RefundApplicationRequest request) {
        if (!SUPPORTED_REASON.equals(request.reasonCode())) {
            throw new UnsupportedRefundReasonException();
        }
        String requestHash = hashRequest(request);
        // 咨询锁与事务同生命周期，避免相同 requestId 在提交前并发穿透。
        idempotencyLogMapper.lockByRequestId(request.requestId());
        RefundIdempotencyLog existing = idempotencyLogMapper.findByRequestId(request.requestId());
        if (existing != null) {
            return replay(existing, requestHash);
        }

        // 锁订单行后，后续政策评估会重新汇总最新退款占用，避免并发超额申请。
        Order order = orderMapper.findByOrderNoForUpdate(request.orderNo());
        if (order == null) {
            throw new OrderNotFoundException();
        }
        RefundEligibilityResponse eligibility = refundPolicyService.evaluateForUpdate(request.orderNo());
        RefundApplicationResponse response = toResponse(request, eligibility);

        RefundIdempotencyLog log = new RefundIdempotencyLog();
        log.setRequestId(request.requestId());
        log.setOrderId(order.getId());
        log.setRequestHash(requestHash);
        idempotencyLogMapper.insertPending(log);

        // 确定性拒绝不伪造退款记录，只保存可重放的拒绝结果。
        if (!"REJECTED".equals(response.decision())) {
            RefundRecord record = new RefundRecord();
            record.setRefundNo(response.refundNo());
            record.setOrderId(order.getId());
            record.setRequestId(request.requestId());
            record.setAmount(response.amount());
            record.setReason(request.reasonCode());
            record.setStatus(response.status());
            record.setDecisionSource("ELIGIBLE".equals(response.decision()) ? "AUTO" : "SYSTEM");
            refundRecordMapper.insert(record);
            outboxService.recordRefundStatus(record);
            if ("REVIEW_REQUIRED".equals(response.decision())) {
                insertApprovalTicket(record, request, response);
            }
        }
        idempotencyLogMapper.updateResponseSnapshot(request.requestId(), toJson(response));
        return response;
    }

    private RefundApplicationResponse replay(RefundIdempotencyLog existing, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyConflictException();
        }
        if (existing.getResponseSnapshot() == null) {
            throw new IdempotencyInProgressException();
        }
        try {
            return objectMapper.readValue(existing.getResponseSnapshot(), RefundApplicationResponse.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid stored idempotency response", exception);
        }
    }

    private RefundApplicationResponse toResponse(
            RefundApplicationRequest request,
            RefundEligibilityResponse eligibility
    ) {
        String status = switch (eligibility.decision()) {
            case "ELIGIBLE" -> "APPROVED";
            case "REVIEW_REQUIRED" -> "PENDING_APPROVAL";
            case "REJECTED" -> "REJECTED";
            default -> throw new IllegalStateException("Unknown refund policy decision");
        };
        String approvalTicketNo = "REVIEW_REQUIRED".equals(eligibility.decision())
                ? "AT-" + UUID.randomUUID().toString().replace("-", "").toUpperCase()
                : null;
        String refundNo = "REJECTED".equals(eligibility.decision())
                ? null
                : "RF-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        return new RefundApplicationResponse(
                refundNo,
                request.orderNo(),
                status,
                eligibility.decision(),
                eligibility.reasonCode(),
                request.reasonCode(),
                eligibility.refundableAmount(),
                approvalTicketNo
        );
    }

    private void insertApprovalTicket(
            RefundRecord record,
            RefundApplicationRequest request,
            RefundApplicationResponse response
    ) {
        ApprovalTicket ticket = new ApprovalTicket();
        ticket.setTicketNo(response.approvalTicketNo());
        ticket.setRefundId(record.getId());
        ticket.setProposedPayload(toJson(Map.of(
                "refundNo", response.refundNo(),
                "orderNo", request.orderNo(),
                "requestId", request.requestId(),
                "amount", response.amount(),
                "requestReasonCode", request.reasonCode(),
                "policyReasonCode", response.policyReasonCode()
        )));
        approvalTicketMapper.insertPending(ticket);
    }

    private String hashRequest(RefundApplicationRequest request) {
        try {
            // 哈希只包含业务编号和原因，金额与资格永远不接受模型输入。
            String canonical = request.orderNo() + "\n" + request.reasonCode();
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to store idempotency response", exception);
        }
    }
}
