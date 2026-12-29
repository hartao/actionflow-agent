package com.actionflow.core.agent.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Agent 只读查询请求。 */
public record AgentQueryRequest(
        @NotBlank @Size(max = 1000) String query,
        @Size(max = 128) String threadId,
        @Min(1) @Max(5) Integer topK
) {
}
