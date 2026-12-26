package com.actionflow.core.refund.exception;

/** 相同 requestId 携带不同请求内容时的冲突异常。 */
public class IdempotencyConflictException extends RuntimeException {
}
