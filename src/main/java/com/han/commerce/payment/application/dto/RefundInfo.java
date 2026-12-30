package com.han.commerce.payment.application.dto;

import com.han.commerce.common.domain.Money;
import com.han.commerce.payment.domain.refund.Refund;

public record RefundInfo(String paymentKey, Money amount, String reasonDescription) {

    public static RefundInfo from(Refund refund) {
        return new RefundInfo(refund.getPaymentKey(), refund.getAmount(), refund.describeReason());
    }

}