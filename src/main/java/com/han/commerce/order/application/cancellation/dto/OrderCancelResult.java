package com.han.commerce.order.application.cancellation.dto;

import com.han.commerce.order.domain.OrderStatus;

public record OrderCancelResult(String orderNo, OrderStatus status, String message) {

    public static OrderCancelResult canceled(String orderNo, String message) {
        return new OrderCancelResult(orderNo, OrderStatus.CANCELED, message);
    }

    public static OrderCancelResult requested(String orderNo, String message) {
        return new OrderCancelResult(orderNo, OrderStatus.CANCEL_REQUESTED, message);
    }

    public boolean isCompleted() {
        return status == OrderStatus.CANCELED;
    }

}