package com.han.commerce.order.application.compensation;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.compensation.dto.CancelTarget;
import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.order.application.recovery.policy.RecoveryPolicy;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.payment.application.PaymentService;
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
    private final RecoveryPolicy recoveryPolicy;
    private final ClockHolder clockHolder;

    public PaymentCancelService(OrderRepository orderRepository,
                                OrderSagaRepository sagaRepository,
                                PaymentService paymentService,
                                RecoveryPolicy recoveryPolicy,
                                ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
        this.recoveryPolicy = recoveryPolicy;
        this.clockHolder = clockHolder;
    }

    @Transactional
    public TransitionOutcome request(SagaClaim claim, Long orderId, Money approvedAmount, String reason) {
        lockOrder(orderId);
        OrderSaga saga = sagaRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (!saga.isInProgress() || !saga.holdsClaim(claim.seq())) {
            return TransitionOutcome.ALREADY_HANDLED;
        }
        LocalDateTime now = clockHolder.now();

        saga.startCompensation(reason, now, now.plus(recoveryPolicy.claimLease()));
        paymentService.requestRefund(orderId, saga.getPaymentKey(), approvedAmount, reason, now);
        return TransitionOutcome.APPLIED;
    }

    @Transactional(readOnly = true)
    public Optional<CancelTarget> loadTarget(SagaClaim claim) {
        OrderSaga saga = sagaRepository.findById(claim.sagaId())
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (!saga.isCompensating() || !saga.holdsClaim(claim.seq())) {
            return Optional.empty();
        }
        RefundInfo refund = paymentService.getRefund(saga.getOrderId());
        return Optional.of(new CancelTarget(saga.getOrderId(), refund.paymentKey(),
                refund.amount(), refund.reason()));
    }

    private void lockOrder(Long orderId) {
        orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
    }

}