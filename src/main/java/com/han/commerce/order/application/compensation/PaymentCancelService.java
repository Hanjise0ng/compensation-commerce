package com.han.commerce.order.application.compensation;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.compensation.dto.CancelTarget;
import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.payment.application.PaymentService;
import com.han.commerce.payment.application.dto.RefundCause;
import com.han.commerce.payment.application.dto.RefundInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class PaymentCancelService {

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final PaymentService paymentService;
    private final ClockHolder clockHolder;

    public PaymentCancelService(OrderRepository orderRepository,
                                OrderSagaRepository sagaRepository,
                                PaymentService paymentService,
                                ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
        this.clockHolder = clockHolder;
    }

    @Transactional
    public TransitionOutcome request(SagaClaim claim, Long orderId, Money approvedAmount, RefundCause cause) {
        lockOrder(orderId);
        OrderSaga saga = sagaRepository.findByTypeAndOrderIdForUpdate(SagaType.PAYMENT, orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (!saga.isInProgress() || !saga.holdsClaim(claim.seq())) {
            return TransitionOutcome.ALREADY_HANDLED;
        }
        LocalDateTime now = clockHolder.now();

        saga.startCompensation(cause.description(), now);
        paymentService.requestRefund(orderId, saga.getPaymentKey(), approvedAmount, cause, now);
        return TransitionOutcome.APPLIED;
    }

    @Transactional(readOnly = true)
    public Optional<CancelTarget> loadTarget(SagaClaim claim) {
        OrderSaga saga = sagaRepository.findById(claim.sagaId())
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (!saga.awaitsPaymentCancel() || !saga.holdsClaim(claim.seq())) {
            return Optional.empty();
        }
        RefundInfo refund = paymentService.getRefund(saga.getOrderId());
        return Optional.of(new CancelTarget(saga.getOrderId(), refund.paymentKey(),
                refund.amount(), refund.reasonDescription()));
    }

    private void lockOrder(Long orderId) {
        orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
    }

}