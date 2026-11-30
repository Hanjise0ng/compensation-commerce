package com.han.commerce.payment.application.port.request;

import com.han.commerce.common.domain.Money;

public record PaymentCancelRequest(String paymentKey, Money amount, String reason) {
}