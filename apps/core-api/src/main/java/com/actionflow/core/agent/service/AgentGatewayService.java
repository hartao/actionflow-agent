package com.actionflow.core.agent.service;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.actionflow.core.agent.dto.request.AgentResumeRequest;
import com.actionflow.core.agent.dto.response.AgentQueryResponse;

/** Agent Engine 网关调用用例接口。 */
public interface AgentGatewayService {

    /** 将只读查询转发到 Python Agent Path。 */
    AgentQueryResponse query(AgentQueryRequest request);

    /** 将 interrupt 恢复请求转发到 Python。 */
    AgentQueryResponse resume(String threadId, AgentResumeRequest request);
}
