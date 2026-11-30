package com.han.commerce.payment.application.port.result;

public record Unknown(String reason) implements PaymentResult {
}