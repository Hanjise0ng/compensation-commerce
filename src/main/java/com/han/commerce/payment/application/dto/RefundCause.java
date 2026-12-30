package com.han.commerce.payment.application.dto;

import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.payment.domain.refund.RefundReason;

public record RefundCause(RefundReason reason, String detail) {

    public static RefundCause confirmFailed(ErrorCode violated) {
        return new RefundCause(RefundReason.ORDER_CONFIRM_FAILED, violated.name());
    }

    public String description() {
        return reason.describe(detail);
    }

}