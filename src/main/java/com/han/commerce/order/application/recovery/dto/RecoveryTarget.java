package com.han.commerce.order.application.recovery.dto;

import com.han.commerce.common.domain.Money;
import com.han.commerce.order.domain.saga.SagaStatus;
import com.han.commerce.payment.application.port.request.PaymentInquiryRequest;
import java.time.LocalDateTime;

public record RecoveryTarget(SagaStatus sagaStatus, LocalDateTime sagaStartedAt, Long orderId, String orderNo,
                             String paymentKey, Money payAmount) {

    public PaymentInquiryRequest toInquiryRequest() {
        return new PaymentInquiryRequest(orderNo, paymentKey, payAmount);
    }

}