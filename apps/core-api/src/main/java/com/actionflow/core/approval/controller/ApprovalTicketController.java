package com.actionflow.core.approval.controller;

import com.actionflow.core.approval.dto.request.ApprovalDecisionRequest;
import com.actionflow.core.approval.dto.response.ApprovalTicketView;
import com.actionflow.core.approval.service.ApprovalTicketService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/** 人工审批工单查询与决策接口。 */
@RestController
class ApprovalTicketController {

    private final ApprovalTicketService approvalTicketService;

    ApprovalTicketController(ApprovalTicketService approvalTicketService) {
        this.approvalTicketService = approvalTicketService;
    }

    /** 按状态查询审批工单，默认查询待审批。 */
    @GetMapping("/api/approval-tickets")
    List<ApprovalTicketView> list(@RequestParam(defaultValue = "PENDING") String status) {
        return approvalTicketService.listByStatus(status);
    }

    /** 审批指定工单，审批人取自当前认证用户。 */
    @PostMapping("/api/approval-tickets/{ticketNo}/decision")
    ApprovalTicketView decide(
            @PathVariable String ticketNo,
            @Valid @RequestBody ApprovalDecisionRequest request,
            Authentication authentication
    ) {
        return approvalTicketService.decide(ticketNo, request, authentication.getName());
    }
}
