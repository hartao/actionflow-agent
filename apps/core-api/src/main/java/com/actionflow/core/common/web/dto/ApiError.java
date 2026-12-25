package com.actionflow.core.common.web.dto;

/** 统一 API 错误响应。 */
public record ApiError(String code, String message) {
}
