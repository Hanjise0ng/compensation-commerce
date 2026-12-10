package com.han.commerce.order.application.checkout;

public enum PaymentConfirmNotice {

    CHECKING("결제 결과를 확인하고 있습니다."),
    CANCELING("주문을 완료하지 못해 결제 취소를 진행하고 있습니다."),
    CANCELED("주문을 완료하지 못해 결제를 취소했습니다.");

    private final String message;

    PaymentConfirmNotice(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

}