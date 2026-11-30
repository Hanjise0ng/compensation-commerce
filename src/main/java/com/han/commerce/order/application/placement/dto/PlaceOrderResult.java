package com.han.commerce.order.application.placement.dto;

import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import java.time.LocalDateTime;

public record PlaceOrderResult(String orderNo, OrderStatus status, long payAmount, LocalDateTime expiresAt) {

    public static PlaceOrderResult from(Order order) {
        return new PlaceOrderResult(order.getOrderNo(), order.getStatus(),
                order.getPayAmount().amount(), order.getExpiresAt());
    }

}