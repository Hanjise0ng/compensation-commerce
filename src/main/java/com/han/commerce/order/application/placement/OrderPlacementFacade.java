package com.han.commerce.order.application.placement;

import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.domain.OrderRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class OrderPlacementFacade {

    private final OrderPlacementService placementService;
    private final OrderRepository orderRepository;

    public OrderPlacementFacade(OrderPlacementService placementService, OrderRepository orderRepository) {
        this.placementService = placementService;
        this.orderRepository = orderRepository;
    }

    public PlaceOrderResult place(PlaceOrderCommand command) {
        return findExisting(command).orElseGet(() -> placeNew(command));
    }

    private PlaceOrderResult placeNew(PlaceOrderCommand command) {
        try {
            return placementService.place(command);
        } catch (DataIntegrityViolationException e) {
            return findExisting(command).orElseThrow(() -> e);
        }
    }

    private Optional<PlaceOrderResult> findExisting(PlaceOrderCommand command) {
        return orderRepository
                .findByMemberIdAndIdempotencyKey(command.memberId(), command.idempotencyKey())
                .map(PlaceOrderResult::from);
    }

}