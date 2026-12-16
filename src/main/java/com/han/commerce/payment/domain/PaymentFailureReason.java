package com.han.commerce.payment.domain;

public enum PaymentFailureReason {
    PG_DECLINED,
    NOT_COMPLETED,
    ORDER_CANCELED,
    ORDER_EXPIRED
}