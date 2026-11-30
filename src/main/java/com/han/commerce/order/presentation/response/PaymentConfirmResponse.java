package com.han.commerce.order.presentation.response;

import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;

public record PaymentConfirmResponse(String orderNo, String status, String message) {

    public static PaymentConfirmResponse from(PaymentConfirmResult result) {
        return new PaymentConfirmResponse(result.orderNo(), result.status().name(), result.message());
    }

}