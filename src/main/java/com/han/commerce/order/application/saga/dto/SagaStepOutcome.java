package com.han.commerce.order.application.saga.dto;

public enum SagaStepOutcome {
    CONFIRMED,
    COMPENSATED,
    POSTPONED,
    SKIPPED,
    CANCEL_REQUESTED,
    CANCELED,
    CANCEL_POSTPONED,
    CANCEL_GAVE_UP
}