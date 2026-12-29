package com.actionflow.core.agent.dto.response;

import java.util.List;
import java.util.Map;

/** Python 只读 Agent 响应及恢复状态。 */
public record AgentQueryResponse(
        String status,
        String threadId,
        String answer,
        String source,
        Double confidence,
        String reasonCode,
        List<Map<String, Object>> chunks,
        Boolean resumeRequired
) {
}
