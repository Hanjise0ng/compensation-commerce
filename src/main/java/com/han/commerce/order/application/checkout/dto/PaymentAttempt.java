package com.han.commerce.order.application.checkout.dto;

import com.han.commerce.common.domain.Money;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.payment.application.port.request.PaymentConfirmRequest;

public record PaymentAttempt(Long orderId, String orderNo, String paymentKey, Money payAmount, SagaClaim claim) {

    public PaymentConfirmRequest toRequest() {
        return new PaymentConfirmRequest(orderNo, paymentKey, payAmount);
    }

}