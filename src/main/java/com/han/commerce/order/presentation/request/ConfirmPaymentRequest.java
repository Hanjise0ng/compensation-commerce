package com.han.commerce.order.presentation.request;

import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;

public record ConfirmPaymentRequest(@NotBlank String orderNo,
                                    @NotBlank String paymentKey,
                                    @PositiveOrZero long amount) {

    public ConfirmPaymentCommand toCommand(Long memberId) {
        return new ConfirmPaymentCommand(memberId, orderNo, paymentKey, amount);
    }

}