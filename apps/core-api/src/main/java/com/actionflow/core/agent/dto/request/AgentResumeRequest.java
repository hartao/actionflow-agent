package com.actionflow.core.agent.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Agent interrupt 恢复请求。 */
public record AgentResumeRequest(
        @NotBlank @Pattern(regexp = "RETRY|STOP") String action,
        @Size(max = 1000) String query
) {
}
