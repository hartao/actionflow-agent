package com.actionflow.core.agent.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 受控退款 ID-Only 请求，禁止接收模型计算的金额或资格结论。 */
public record GuardedRefundRequest(
        @NotBlank @Size(max = 1000) String query,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^\\S+$") String orderNo,
        @NotBlank @Size(max = 64) String reasonCode,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9:_-]{8,128}$") String requestId,
        @Min(1) @Max(5) Integer topK
) {
}