package com.han.commerce.order.application.placement.dto;

import java.util.List;

public record PlaceOrderCommand(Long memberId, String idempotencyKey, List<Item> items, Long memberCouponId, long pointAmount) {

    public PlaceOrderCommand {
        items = List.copyOf(items);
    }

    public record Item(Long productId, int quantity) {
    }

}