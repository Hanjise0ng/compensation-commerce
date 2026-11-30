package com.han.commerce.order.application.checkout.dto;

public record ConfirmPaymentCommand(Long memberId, String orderNo, String paymentKey, long amount) {
}