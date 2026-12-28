package com.actionflow.core.approval.service.impl;

import com.actionflow.core.approval.dto.request.ApprovalReviewRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;
import com.actionflow.core.approval.exception.UnsupportedReviewReasonException;
import com.actionflow.core.approval.mapper.ApprovalTicketMapper;
import com.actionflow.core.approval.service.ApprovalReviewService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** 通用人工复核创建与确定性去重实现。 */
@Service
public class ApprovalReviewServiceImpl implements ApprovalReviewService {

    private static final Set<String> REASON_CODES = Set.of(
            "TOOL_NOT_ALLOWED", "VALIDATION_FAILED", "TOOL_FAILED", "TOOL_TIMEOUT",
            "CONSECUTIVE_FAILURES", "MAX_STEPS_EXCEEDED", "LOW_CONFIDENCE",
            "NO_POLICY_MATCH", "ANSWER_SERVICE_UNAVAILABLE"
    );

    private final ApprovalTicketMapper approvalTicketMapper;
    private final ObjectMapper objectMapper;

    public ApprovalReviewServiceImpl(ApprovalTicketMapper approvalTicketMapper, ObjectMapper objectMapper) {
        this.approvalTicketMapper = approvalTicketMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public ApprovalTicketView createReview(ApprovalReviewRequest request) {
        if (!REASON_CODES.contains(request.reasonCode())) {
            throw new UnsupportedReviewReasonException();
        }
        String ticketNo = ticketNo(request);
        Map<String, Object> payload = new HashMap<>();
        payload.put("traceId", request.traceId());
        payload.put("toolCallId", request.toolCallId());
        payload.put("reasonCode", request.reasonCode());
        payload.put("orderNo", request.orderNo());
        payload.put("toolName", request.toolName());
        payload.put("message", request.message());
        approvalTicketMapper.insertGenericReview(ticketNo, request.traceId(), toJson(payload));
        return approvalTicketMapper.findViewByTicketNo(ticketNo);
    }

    private String ticketNo(ApprovalReviewRequest request) {
        try {
            String canonical = request.traceId() + "\n" + (request.toolCallId() == null ? "" : request.toolCallId());
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return "AT-" + java.util.HexFormat.of().formatHex(hash).substring(0, 48).toUpperCase();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize review payload", exception);
        }
    }
}
