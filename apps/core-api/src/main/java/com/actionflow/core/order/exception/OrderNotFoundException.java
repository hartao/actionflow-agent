package com.actionflow.core.order.exception;

/** 订单不存在异常。 */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException() {
        super("Order not found");
    }
}
