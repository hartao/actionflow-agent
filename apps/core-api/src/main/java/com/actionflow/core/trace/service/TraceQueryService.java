package com.actionflow.core.trace.service;

import com.actionflow.core.trace.dto.response.AuditToolCallView;
import com.actionflow.core.trace.dto.response.OutboxTraceResponse;

import java.util.List;

/** 工具调用与 Outbox 排障查询用例。 */
public interface TraceQueryService {

    /** 按精确 traceId 查询工具调用，limit 必须为 1～50。 */
    List<AuditToolCallView> listToolCalls(String traceId, Integer limit);

    /** 按业务编号查询 Outbox 和内部通知，编号为空时查询最近记录。 */
    OutboxTraceResponse listOutbox(String aggregateId, Integer limit);
}