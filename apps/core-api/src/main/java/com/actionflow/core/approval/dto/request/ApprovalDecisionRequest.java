package com.actionflow.core.approval.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 人工审批决定请求。 */
public record ApprovalDecisionRequest(
        @NotBlank @Pattern(regexp = "APPROVE|REJECT") String decision,
        @NotBlank @Size(max = 1000) String decisionReason
) {
}
