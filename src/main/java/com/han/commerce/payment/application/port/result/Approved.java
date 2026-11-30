package com.han.commerce.payment.application.port.result;

import com.han.commerce.common.domain.Money;
import java.time.LocalDateTime;

public record Approved(String paymentKey, Money approvedAmount, String method, LocalDateTime approvedAt) implements PaymentResult {
}