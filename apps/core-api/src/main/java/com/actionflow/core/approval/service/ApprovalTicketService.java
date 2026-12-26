package com.actionflow.core.approval.service;

import com.actionflow.core.approval.dto.request.ApprovalDecisionRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;

import java.util.List;

/** 人工审批工单反应用例接口。 */
public interface ApprovalTicketService {

    /** 按状态查询审批工单。 */
    List<ApprovalTicketView> listByStatus(String status);

    /** 锁定并审批待处理工单，同时更新关联退款状态。 */
    ApprovalTicketView decide(String ticketNo, ApprovalDecisionRequest request, String approverUsername);
}
