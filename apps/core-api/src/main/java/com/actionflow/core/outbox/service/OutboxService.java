package com.actionflow.core.outbox.service;

import com.actionflow.core.refund.entity.RefundRecord;

/** 退款状态变化事件记录用例接口。 */
public interface OutboxService {

    /** 在业务事务内按退款单和状态幂等记录事件。 */
    void recordRefundStatus(RefundRecord record);
}
