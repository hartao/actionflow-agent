package com.actionflow.core.refund.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** ID-Only 退款申请请求。 */
public record RefundApplicationRequest(
        @NotBlank @Size(max = 64) String orderNo,
        @NotBlank @Size(max = 64) String reasonCode,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9:_-]{8,128}$") String requestId
) {
}
