package com.han.commerce.order.application.cancellation;

public enum OrderCancelNotice {

    CANCELED("주문을 취소했습니다.");

    private final String message;

    OrderCancelNotice(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

}