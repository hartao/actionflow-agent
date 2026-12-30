package com.actionflow.core.common.web.advice;

import com.actionflow.core.approval.exception.ApprovalStateConflictException;
import com.actionflow.core.approval.exception.ApprovalTicketNotFoundException;
import com.actionflow.core.approval.exception.UnsupportedApprovalStatusException;
import com.actionflow.core.approval.exception.UnsupportedReviewReasonException;
import com.actionflow.core.agent.exception.AgentGatewayException;
import com.actionflow.core.common.web.dto.ApiError;
import com.actionflow.core.order.exception.OrderNotFoundException;
import com.actionflow.core.refund.exception.IdempotencyConflictException;
import com.actionflow.core.refund.exception.IdempotencyInProgressException;
import com.actionflow.core.refund.exception.UnsupportedRefundReasonException;
import com.actionflow.core.trace.exception.InvalidTraceQueryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 统一处理 Controller 异常并转换为 API 错误响应。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(OrderNotFoundException.class)
    ResponseEntity<ApiError> handleOrderNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("ORDER_NOT_FOUND", "Order not found"));
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<ApiError> handleBadCredentials() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiError("INVALID_CREDENTIALS", "Invalid username or password"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> handleValidation() {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION_ERROR", "Invalid request"));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadableRequest() {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_REQUEST", "Invalid request body"));
    }

    @ExceptionHandler(UnsupportedRefundReasonException.class)
    ResponseEntity<ApiError> handleUnsupportedReason() {
        return ResponseEntity.badRequest()
                .body(new ApiError("UNSUPPORTED_REASON_CODE", "Unsupported refund reason code"));
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ApiError> handleIdempotencyConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("IDEMPOTENCY_CONFLICT", "requestId is already used with different content"));
    }

    @ExceptionHandler(IdempotencyInProgressException.class)
    ResponseEntity<ApiError> handleIdempotencyInProgress() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("REQUEST_IN_PROGRESS", "Request is still in progress"));
    }

    @ExceptionHandler(ApprovalTicketNotFoundException.class)
    ResponseEntity<ApiError> handleApprovalNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("APPROVAL_TICKET_NOT_FOUND", "Approval ticket not found"));
    }

    @ExceptionHandler(ApprovalStateConflictException.class)
    ResponseEntity<ApiError> handleApprovalConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("APPROVAL_STATE_CONFLICT", "Approval ticket is already decided or inconsistent"));
    }

    @ExceptionHandler(UnsupportedApprovalStatusException.class)
    ResponseEntity<ApiError> handleUnsupportedApprovalStatus() {
        return ResponseEntity.badRequest()
                .body(new ApiError("UNSUPPORTED_TICKET_STATUS", "Unsupported approval ticket status"));
    }
    @ExceptionHandler(UnsupportedReviewReasonException.class)
    ResponseEntity<ApiError> handleUnsupportedReviewReason() {
        return ResponseEntity.badRequest()
                .body(new ApiError("UNSUPPORTED_REVIEW_REASON", "Unsupported review reason code"));
    }
    @ExceptionHandler(AgentGatewayException.class)
    ResponseEntity<ApiError> handleAgentGateway(AgentGatewayException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(new ApiError(exception.getCode(), "Agent engine request failed"));
    }
    @ExceptionHandler(InvalidTraceQueryException.class)
    ResponseEntity<ApiError> handleInvalidTraceQuery() {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_TRACE_QUERY", "traceId is required and limit must be between 1 and 50"));
    }
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiError> handleDataAccess(DataAccessException exception) {
        log.error("Database access failed", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError("INTERNAL_ERROR", "Internal server error"));
    }
}
