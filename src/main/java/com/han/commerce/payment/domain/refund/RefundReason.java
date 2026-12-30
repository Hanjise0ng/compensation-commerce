package com.han.commerce.payment.domain.refund;

public enum RefundReason {
    ORDER_CONFIRM_FAILED("주문 확정 실패");

    private final String description;

    RefundReason(String description) {
        this.description = description;
    }

    public String describe(String detail) {
        if (detail == null) {
            return description;
        }
        return description + ": " + detail;
    }

}