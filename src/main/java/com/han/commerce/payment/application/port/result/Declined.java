package com.han.commerce.payment.application.port.result;

public record Declined(String code, String message) implements PaymentResult {
}