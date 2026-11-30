package com.han.commerce.order.application.checkout.dto;

public record PaymentConfirmResult(String orderNo, PaymentConfirmStatus status, String message) {

    public static PaymentConfirmResult paid(String orderNo) {
        return new PaymentConfirmResult(orderNo, PaymentConfirmStatus.PAID, null);
    }

    public static PaymentConfirmResult failed(String orderNo, String message) {
        return new PaymentConfirmResult(orderNo, PaymentConfirmStatus.FAILED, message);
    }

    public static PaymentConfirmResult pending(String orderNo, String message) {
        return new PaymentConfirmResult(orderNo, PaymentConfirmStatus.PENDING, message);
    }

}