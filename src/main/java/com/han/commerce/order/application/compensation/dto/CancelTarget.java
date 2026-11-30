package com.han.commerce.order.application.compensation.dto;

import com.han.commerce.common.domain.Money;
import com.han.commerce.payment.application.port.request.PaymentCancelRequest;

public record CancelTarget(Long sagaId, Long orderId, String paymentKey, Money amount, String reason) {

    public PaymentCancelRequest toCancelRequest() {
        return new PaymentCancelRequest(paymentKey, amount, reason);
    }

}