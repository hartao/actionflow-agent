package com.actionflow.core.agent.controller;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.actionflow.core.agent.service.AgentStreamService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Java 统一 Agent SSE 流式入口。 */
@RestController
class AgentStreamController {

    private final AgentStreamService agentStreamService;

    AgentStreamController(AgentStreamService agentStreamService) {
        this.agentStreamService = agentStreamService;
    }

    /** 将 Python 的节点事件和最终状态以 SSE 转发。 */
    @PostMapping("/api/agent/stream")
    ResponseEntity<SseEmitter> stream(@Valid @RequestBody AgentQueryRequest request) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/event-stream;charset=UTF-8"))
                .body(agentStreamService.stream(request));
    }
}
