package com.actionflow.core.approval.service;

import com.actionflow.core.approval.dto.request.ApprovalReviewRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;

/** 通用人工复核创建用例接口。 */
public interface ApprovalReviewService {

    /** 创建或返回同一 trace/toolCall 对应的复核工单。 */
    ApprovalTicketView createReview(ApprovalReviewRequest request);
}
