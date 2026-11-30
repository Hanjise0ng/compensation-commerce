package com.han.commerce.order.application.query.dto;

import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderItem;
import com.han.commerce.order.domain.OrderStatus;
import java.time.LocalDateTime;
import java.util.List;

public record OrderDetail(String orderNo, OrderStatus status, long totalAmount, long discountAmount,
                          long pointAmount, long payAmount, LocalDateTime orderedAt, LocalDateTime expiresAt, List<Item> items) {

    public static OrderDetail from(Order order) {
        return new OrderDetail(order.getOrderNo(), order.getStatus(),
                order.getTotalAmount().amount(), order.getDiscountAmount().amount(),
                order.getPointAmount().amount(), order.getPayAmount().amount(),
                order.getOrderedAt(), order.getExpiresAt(),
                order.getItems().stream().map(Item::from).toList());
    }

    public record Item(Long productId, String productName, long unitPrice, int quantity) {

        public static Item from(OrderItem item) {
            return new Item(item.getProductId(), item.getProductName(),
                    item.getUnitPrice().amount(), item.getQuantity());
        }
    }

}