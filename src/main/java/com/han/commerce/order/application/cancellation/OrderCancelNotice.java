package com.han.commerce.order.application.cancellation;

public enum OrderCancelNotice {

    CANCELED("주문을 취소했습니다."),
    REQUESTED("주문 취소를 접수했습니다. 환불이 끝나면 취소가 완료됩니다.");

    private final String message;

    OrderCancelNotice(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

}