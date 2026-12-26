package com.actionflow.core.refund.exception;

/** 幂等请求尚未生成可重放响应时的冲突异常。 */
public class IdempotencyInProgressException extends RuntimeException {
}
