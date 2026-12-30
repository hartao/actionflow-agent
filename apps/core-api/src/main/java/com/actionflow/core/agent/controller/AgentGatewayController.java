package com.actionflow.core.agent.controller;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.actionflow.core.agent.dto.request.AgentResumeRequest;
import com.actionflow.core.agent.dto.request.GuardedRefundRequest;
import com.actionflow.core.agent.dto.response.GuardedRefundResponse;
import com.actionflow.core.agent.dto.response.AgentQueryResponse;
import com.actionflow.core.agent.service.AgentGatewayService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Java 统一 Agent 查询入口。 */
@RestController
class AgentGatewayController {

    private final AgentGatewayService agentGatewayService;

    AgentGatewayController(AgentGatewayService agentGatewayService) {
        this.agentGatewayService = agentGatewayService;
    }

    /** 将只读 Agent 查询转发到 Python。 */
    @PostMapping("/api/agent/query")
    AgentQueryResponse query(@Valid @RequestBody AgentQueryRequest request) {
        return agentGatewayService.query(request);
    }

    /** 将受控退款申请转发到 Python Harness，调用方不能提供金额或资格结论。 */
    @PostMapping("/api/agent/guarded-refunds/apply")
    GuardedRefundResponse applyGuardedRefund(@Valid @RequestBody GuardedRefundRequest request) {
        return agentGatewayService.applyGuardedRefund(request);
    }

    /** 将 interrupt 恢复请求转发到 Python。 */
    @PostMapping("/api/agent/threads/{threadId}/resume")
    AgentQueryResponse resume(@PathVariable String threadId, @Valid @RequestBody AgentResumeRequest request) {
        return agentGatewayService.resume(threadId, request);
    }
}
