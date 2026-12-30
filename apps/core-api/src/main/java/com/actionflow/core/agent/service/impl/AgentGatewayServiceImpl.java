package com.actionflow.core.agent.service.impl;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.actionflow.core.agent.dto.request.AgentResumeRequest;
import com.actionflow.core.agent.dto.request.GuardedRefundRequest;
import com.actionflow.core.agent.dto.response.GuardedRefundResponse;
import com.actionflow.core.agent.dto.response.AgentQueryResponse;
import com.actionflow.core.agent.exception.AgentGatewayException;
import com.actionflow.core.agent.service.AgentGatewayService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** 使用 RestClient 转发 Agent 查询与受控退款，并统一脱敏错误响应。 */
@Service
public class AgentGatewayServiceImpl implements AgentGatewayService {

    private final RestClient.Builder agentEngineRestClientBuilder;
    private final ObjectMapper objectMapper;

    public AgentGatewayServiceImpl(RestClient.Builder agentEngineRestClientBuilder, ObjectMapper objectMapper) {
        this.agentEngineRestClientBuilder = agentEngineRestClientBuilder;
        this.objectMapper = objectMapper;
    }

    @Override
    public AgentQueryResponse query(AgentQueryRequest request) {
        return post("/api/agent/query", request, AgentQueryResponse.class);
    }

    @Override
    public AgentQueryResponse resume(String threadId, AgentResumeRequest request) {
        if ("RETRY".equals(request.action())
                && (request.query() == null || request.query().isBlank())) {
            throw new AgentGatewayException(HttpStatus.BAD_REQUEST, "INVALID_RESUME_QUERY");
        }
        return post("/api/agent/threads/" + threadId + "/resume", request, AgentQueryResponse.class);
    }

    @Override
    public GuardedRefundResponse applyGuardedRefund(GuardedRefundRequest request) {
        return post("/api/guarded-refunds/apply", request, GuardedRefundResponse.class);
    }

    /** 调用 Python 受控接口并将网络/HTTP 异常映射为网关异常。 */
    private <T> T post(String path, Object request, Class<T> responseType) {

        try {
            return agentEngineRestClientBuilder.build().post()
                    .uri(path)
                    .body(request)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException exception) {
            throw mapResponseError(exception);
        } catch (ResourceAccessException exception) {
            throw new AgentGatewayException(HttpStatus.SERVICE_UNAVAILABLE, "AGENT_ENGINE_UNAVAILABLE");
        }
    }

    /** 仅提取可公开的 code，忽略 Python 非 JSON 内部错误。 */
    private AgentGatewayException mapResponseError(RestClientResponseException exception) {
        String code = "AGENT_ENGINE_ERROR";
        try {
            JsonNode body = objectMapper.readTree(exception.getResponseBodyAsString());
            code = body.path("code").asText(code);
        } catch (Exception ignored) {
            // 非 JSON 错误不转发给调用方，避免泄露 Python 内部细节。
        }
        return new AgentGatewayException(HttpStatus.valueOf(exception.getStatusCode().value()), code);
    }
}
