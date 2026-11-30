package com.han.commerce.order.presentation.response;

import com.han.commerce.order.application.query.dto.OrderDetail;
import java.time.LocalDateTime;
import java.util.List;

public record OrderDetailResponse(String orderNo, String status, long totalAmount, long discountAmount,
                                  long pointAmount, long payAmount, LocalDateTime orderedAt,
                                  LocalDateTime expiresAt, List<Item> items) {

    public static OrderDetailResponse from(OrderDetail detail) {
        return new OrderDetailResponse(detail.orderNo(), detail.status().name(),
                detail.totalAmount(), detail.discountAmount(), detail.pointAmount(), detail.payAmount(),
                detail.orderedAt(), detail.expiresAt(),
                detail.items().stream().map(Item::from).toList());
    }

    public record Item(Long productId, String productName, long unitPrice, int quantity) {

        public static Item from(OrderDetail.Item item) {
            return new Item(item.productId(), item.productName(), item.unitPrice(), item.quantity());
        }
    }

}