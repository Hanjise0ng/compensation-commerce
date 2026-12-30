package com.han.commerce.order.application.compensation;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.payment.application.PaymentService;
import com.han.commerce.payment.application.dto.PaymentFailure;
import com.han.commerce.payment.application.dto.RefundInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class OrderCompensationService {

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final PaymentService paymentService;
    private final OrderResourceReleaser resourceReleaser;
    private final ClockHolder clockHolder;

    public OrderCompensationService(OrderRepository orderRepository,
                                    OrderSagaRepository sagaRepository,
                                    PaymentService paymentService,
                                    OrderResourceReleaser resourceReleaser,
                                    ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
        this.resourceReleaser = resourceReleaser;
        this.clockHolder = clockHolder;
    }

    @Transactional
    public TransitionOutcome compensate(Long orderId, PaymentFailure failure) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
        OrderSaga saga = findSaga(orderId);
        if (!saga.isInProgress()) {
            return TransitionOutcome.ALREADY_HANDLED;
        }
        order.fail(failure.message());
        resourceReleaser.release(order);
        paymentService.fail(orderId, failure);
        saga.compensated(clockHolder.now());
        return TransitionOutcome.APPLIED;
    }

    @Transactional
    public TransitionOutcome closeAfterPaymentCancel(Long orderId, Long sagaId, LocalDateTime canceledAt) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
        OrderSaga saga = sagaRepository.findByIdForUpdate(sagaId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (!saga.awaitsPaymentCancel()) {
            return TransitionOutcome.ALREADY_HANDLED;
        }
        if (saga.isRefund()) {
            closeAsCanceled(order, saga);
        } else {
            closeAsFailed(order, saga);
        }
        paymentService.completeCancel(orderId, canceledAt);
        return TransitionOutcome.APPLIED;
    }

    private void closeAsCanceled(Order order, OrderSaga refundSaga) {
        LocalDateTime now = clockHolder.now();
        order.completeCancel(now);
        resourceReleaser.restock(order);
        refundSaga.complete(now);
    }

    private void closeAsFailed(Order order, OrderSaga paymentSaga) {
        RefundInfo refund = paymentService.getRefund(order.getId());
        order.fail(refund.reasonDescription());
        resourceReleaser.release(order);
        paymentSaga.compensated(clockHolder.now());
    }

    private OrderSaga findSaga(Long orderId) {
        return sagaRepository.findByTypeAndOrderIdForUpdate(SagaType.PAYMENT, orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
    }

}