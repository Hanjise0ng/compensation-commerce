package com.han.commerce.order.presentation.request;

import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

public record PlaceOrderRequest(@NotEmpty @Valid List<Item> items,
                                Long memberCouponId,
                                @PositiveOrZero long pointAmount) {

    public PlaceOrderCommand toCommand(Long memberId, String idempotencyKey) {
        List<PlaceOrderCommand.Item> commandItems = items.stream()
                .map(item -> new PlaceOrderCommand.Item(item.productId(), item.quantity()))
                .toList();
        return new PlaceOrderCommand(memberId, idempotencyKey, commandItems, memberCouponId, pointAmount);
    }

    public record Item(@NotNull Long productId, @Positive int quantity) {
    }

}