package com.han.commerce.order.domain;

public enum OrderStatus {
    PENDING,
    PAYING,
    PAID,
    FAILED,
    EXPIRED,
    CANCEL_REQUESTED,
    CANCELED
}