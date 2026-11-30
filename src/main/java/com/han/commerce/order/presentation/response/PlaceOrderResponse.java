package com.han.commerce.order.presentation.response;

import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import java.time.LocalDateTime;

public record PlaceOrderResponse(String orderNo, String status, long payAmount, LocalDateTime expiresAt) {

    public static PlaceOrderResponse from(PlaceOrderResult result) {
        return new PlaceOrderResponse(result.orderNo(), result.status().name(),
                result.payAmount(), result.expiresAt());
    }

}