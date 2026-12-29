package com.actionflow.core.agent.exception;

import org.springframework.http.HttpStatus;

/** Agent Engine 调用失败及可安全返回的错误码。 */
public class AgentGatewayException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public AgentGatewayException(HttpStatus status, String code) {
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
