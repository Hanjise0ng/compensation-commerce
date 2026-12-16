package com.han.commerce.payment.application.dto;

import com.han.commerce.payment.domain.PaymentFailureReason;

public record PaymentFailure(PaymentFailureReason reason, String pgCode, String message) {

    public static PaymentFailure declined(String pgCode, String pgMessage) {
        return new PaymentFailure(PaymentFailureReason.PG_DECLINED, pgCode, pgMessage);
    }

    public static PaymentFailure notCompleted(String pgReason) {
        return new PaymentFailure(PaymentFailureReason.NOT_COMPLETED, null, pgReason);
    }

    public static PaymentFailure orderCanceled() {
        return new PaymentFailure(PaymentFailureReason.ORDER_CANCELED, null, null);
    }

    public static PaymentFailure orderExpired() {
        return new PaymentFailure(PaymentFailureReason.ORDER_EXPIRED, null, null);
    }

}