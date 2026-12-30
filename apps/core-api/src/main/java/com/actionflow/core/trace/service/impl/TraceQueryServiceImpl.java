package com.actionflow.core.trace.service.impl;

import com.actionflow.core.trace.dto.response.AuditToolCallView;
import com.actionflow.core.trace.dto.response.OutboxTraceResponse;
import com.actionflow.core.trace.exception.InvalidTraceQueryException;
import com.actionflow.core.trace.mapper.TraceQueryMapper;
import com.actionflow.core.trace.service.TraceQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 有界、脱敏的排障查询实现。 */
@Service
public class TraceQueryServiceImpl implements TraceQueryService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    private final TraceQueryMapper traceQueryMapper;

    public TraceQueryServiceImpl(TraceQueryMapper traceQueryMapper) {
        this.traceQueryMapper = traceQueryMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditToolCallView> listToolCalls(String traceId, Integer limit) {
        if (traceId == null || traceId.isBlank()) {
            throw new InvalidTraceQueryException();
        }
        return traceQueryMapper.findToolCalls(traceId.trim(), normalizeLimit(limit));
    }

    @Override
    @Transactional(readOnly = true)
    public OutboxTraceResponse listOutbox(String aggregateId, Integer limit) {
        String normalized = aggregateId == null || aggregateId.isBlank() ? null : aggregateId.trim();
        int normalizedLimit = normalizeLimit(limit);
        return new OutboxTraceResponse(
                traceQueryMapper.findOutboxEvents(normalized, normalizedLimit),
                traceQueryMapper.findNotificationDeliveries(normalized, normalizedLimit)
        );
    }

    /** 不使用静默夹取，非法 limit 明确返回 400，避免调用方误解查询范围。 */
    private int normalizeLimit(Integer limit) {
        int value = limit == null ? DEFAULT_LIMIT : limit;
        if (value < 1 || value > MAX_LIMIT) {
            throw new InvalidTraceQueryException();
        }
        return value;
    }
}