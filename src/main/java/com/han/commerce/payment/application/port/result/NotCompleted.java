package com.han.commerce.payment.application.port.result;

public record NotCompleted(String reason) implements PaymentResult {
}