package com.actionflow.core.trace.controller;

import com.actionflow.core.trace.dto.response.AuditToolCallView;
import com.actionflow.core.trace.dto.response.OutboxTraceResponse;
import com.actionflow.core.trace.service.TraceQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** ADMIN/APPROVER 使用的工具审计与 Outbox 只读排障入口。 */
@RestController
class TraceQueryController {

    private final TraceQueryService traceQueryService;

    TraceQueryController(TraceQueryService traceQueryService) {
        this.traceQueryService = traceQueryService;
    }

    /** 按 traceId 查询工具调用，不返回请求/响应 payload。 */
    @GetMapping("/api/traces/tool-calls")
    List<AuditToolCallView> toolCalls(
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) Integer limit
    ) {
        return traceQueryService.listToolCalls(traceId, limit);
    }

    /** 查询 Outbox 及内部通知，可按退款单号过滤且不返回 payload/收件人/正文。 */
    @GetMapping("/api/traces/outbox")
    OutboxTraceResponse outbox(
            @RequestParam(required = false) String aggregateId,
            @RequestParam(required = false) Integer limit
    ) {
        return traceQueryService.listOutbox(aggregateId, limit);
    }
}