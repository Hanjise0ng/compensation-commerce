package com.han.commerce.payment.application.port.result;

public record CancelFailed(String reason) implements CancelResult {
}