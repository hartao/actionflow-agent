package com.actionflow.core.approval.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 通用人工复核创建请求。 */
public record ApprovalReviewRequest(
        @NotBlank @Size(max = 128) String traceId,
        @Size(max = 128) String toolCallId,
        @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,64}$") String reasonCode,
        @Size(max = 64) String orderNo,
        @Size(max = 128) String toolName,
        @NotBlank @Size(max = 1000) String message
) {
}
