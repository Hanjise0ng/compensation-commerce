package com.han.commerce.payment.application.port.request;

import com.han.commerce.common.domain.Money;

public record PaymentInquiryRequest(String orderNo, String paymentKey, Money amount) {
}