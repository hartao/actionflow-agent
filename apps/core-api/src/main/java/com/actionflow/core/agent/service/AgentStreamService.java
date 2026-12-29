package com.actionflow.core.agent.service;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Agent SSE 流式调用用例接口。 */
public interface AgentStreamService {

    /** 将 Python SSE 节点事件转发给调用方。 */
    SseEmitter stream(AgentQueryRequest request);
}
