package com.han.commerce.order.presentation.response;

import com.han.commerce.order.application.cancellation.dto.OrderCancelResult;

public record OrderCancelResponse(String orderNo, String status, String message) {

    public static OrderCancelResponse from(OrderCancelResult result) {
        return new OrderCancelResponse(result.orderNo(), result.status().name(), result.message());
    }

}