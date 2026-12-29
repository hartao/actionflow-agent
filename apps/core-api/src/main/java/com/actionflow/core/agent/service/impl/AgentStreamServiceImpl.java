package com.actionflow.core.agent.service.impl;

import com.actionflow.core.agent.dto.request.AgentQueryRequest;
import com.actionflow.core.agent.service.AgentStreamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** 在虚拟线程中逐行读取 Python SSE，并转发节点、完成和脱敏错误事件。 */
@Service
public class AgentStreamServiceImpl implements AgentStreamService {

    private static final Logger log = LoggerFactory.getLogger(AgentStreamServiceImpl.class);

    private final RestClient.Builder agentEngineRestClientBuilder;

    public AgentStreamServiceImpl(RestClient.Builder agentEngineRestClientBuilder) {
        this.agentEngineRestClientBuilder = agentEngineRestClientBuilder;
    }

    @Override
    public SseEmitter stream(AgentQueryRequest request) {
        SseEmitter emitter = new SseEmitter(60_000L);
        // Controller 必须先返回 emitter；虚拟线程承接阻塞式逐行读取，不占用 Tomcat 平台线程。
        Thread.startVirtualThread(() -> forwardStream(request, emitter));
        return emitter;
    }

    /** 复用网关连接/读取超时，避免为 SSE 再引入一套 HTTP 客户端配置。 */
    private void forwardStream(AgentQueryRequest request, SseEmitter emitter) {
        try {
            agentEngineRestClientBuilder.build().post()
                    .uri("/api/agent/stream")
                    .body(request)
                    .exchange((upstreamRequest, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new IOException("Agent stream returned HTTP " + response.getStatusCode().value());
                        }
                        // exchange 直接暴露原始响应体，避免消息转换器缓存或拒绝 text/event-stream。
                        forwardLines(response.getBody(), emitter);
                        return null;
                    });
            emitter.complete();
        } catch (Exception exception) {
            completeWithPublicError(emitter, exception);
        }
    }

    /** 只转发 SSE 的 event/data 行，不把整个流聚合成大 JSON。 */
    private void forwardLines(InputStream body, SseEmitter emitter) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
        String eventName = "message";
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith("event:")) {
                eventName = line.substring("event:".length()).trim();
            } else if (line.startsWith("data:")) {
                String data = line.substring("data:".length()).trim();
                if (!data.isEmpty()) {
                    emitter.send(SseEmitter.event().name(eventName).data(data, MediaType.APPLICATION_JSON));
                }
            } else if (line.isEmpty()) {
                eventName = "message";
            }
        }
    }

    /** HTTP 已开始后无法改成 503，因此用公开 error 事件告知调用方并隐藏上游内部细节。 */
    private void completeWithPublicError(SseEmitter emitter, Exception exception) {
        log.warn("Agent SSE stream failed", exception);
        try {
            emitter.send(SseEmitter.event().name("error").data(
                    Map.of("code", "AGENT_STREAM_UNAVAILABLE", "message", "Agent stream is unavailable"),
                    MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (IOException | IllegalStateException sendFailure) {
            emitter.completeWithError(sendFailure);
        }
    }
}
