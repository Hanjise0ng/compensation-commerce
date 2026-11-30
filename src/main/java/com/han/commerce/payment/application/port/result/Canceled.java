package com.han.commerce.payment.application.port.result;

import java.time.LocalDateTime;

public record Canceled(LocalDateTime canceledAt) implements CancelResult {
}