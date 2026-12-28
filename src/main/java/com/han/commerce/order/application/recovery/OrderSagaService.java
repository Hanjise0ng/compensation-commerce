package com.han.commerce.order.application.recovery;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.RecoveryTarget;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.order.application.recovery.policy.RecoveryPolicy;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.order.domain.saga.SagaStep;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class OrderSagaService {

    private final OrderSagaRepository sagaRepository;
    private final OrderRepository orderRepository;
    private final RecoveryPolicy recoveryPolicy;
    private final ClockHolder clockHolder;

    public OrderSagaService(OrderSagaRepository sagaRepository,
                            OrderRepository orderRepository,
                            RecoveryPolicy recoveryPolicy,
                            ClockHolder clockHolder) {
        this.sagaRepository = sagaRepository;
        this.orderRepository = orderRepository;
        this.recoveryPolicy = recoveryPolicy;
        this.clockHolder = clockHolder;
    }

    @Transactional(readOnly = true)
    public List<Long> findDueSagaIds(int limit) {
        return sagaRepository.findDueIds(clockHolder.now(), limit);
    }

    @Transactional(readOnly = true)
    public RecoveryTarget loadTarget(Long sagaId) {
        OrderSaga saga = findSaga(sagaId);
        Order order = orderRepository.findById(saga.getOrderId())
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
        return new RecoveryTarget(saga.nextStep(), saga.getStartedAt(), order.getId(), order.getOrderNo(),
                saga.getPaymentKey(), order.getPayAmount());
    }

    @Transactional
    public Optional<SagaClaim> claim(Long sagaId) {
        OrderSaga saga = findSagaForUpdate(sagaId);
        LocalDateTime now = clockHolder.now();
        if (!saga.claim(now, now.plus(recoveryPolicy.claimLease()))) {
            return Optional.empty();
        }
        return Optional.of(new SagaClaim(saga.getId(), saga.getClaimSeq()));
    }

    @Transactional
    public RecoveryOutcome recordCancelFailure(SagaClaim claim, String reason) {
        OrderSaga saga = findSagaForUpdate(claim.sagaId());
        if (!saga.awaitsPaymentCancel() || !saga.holdsClaim(claim.seq())) {
            return RecoveryOutcome.SKIPPED;
        }
        return delayCancel(saga, reason);
    }

    @Transactional
    public RecoveryOutcome postpone(SagaClaim claim, String reason) {
        OrderSaga saga = findSagaForUpdate(claim.sagaId());
        if (saga.nextStep() != SagaStep.INQUIRE_PAYMENT || !saga.holdsClaim(claim.seq())) {
            return RecoveryOutcome.SKIPPED;
        }
        return delayCheck(saga, reason);
    }

    @Transactional
    public RecoveryOutcome recordFailure(SagaClaim claim, String reason) {
        OrderSaga saga = findSagaForUpdate(claim.sagaId());
        if (!saga.holdsClaim(claim.seq())) {
            return RecoveryOutcome.SKIPPED;
        }
        return switch (saga.nextStep()) {
            case INQUIRE_PAYMENT -> delayCheck(saga, reason);
            case CANCEL_PAYMENT -> delayCancel(saga, reason);
            case NONE -> RecoveryOutcome.SKIPPED;
        };
    }

    private RecoveryOutcome delayCheck(OrderSaga saga, String reason) {
        saga.postpone(reason, clockHolder.now().plus(recoveryPolicy.retryDelay(saga.getAttemptCount() + 1)));
        return RecoveryOutcome.POSTPONED;
    }

    private RecoveryOutcome delayCancel(OrderSaga saga, String reason) {
        LocalDateTime now = clockHolder.now();
        int attempt = saga.getAttemptCount() + 1;
        if (recoveryPolicy.isCancelExhausted(attempt)) {
            saga.giveUp(reason, now);
            return RecoveryOutcome.CANCEL_GAVE_UP;
        }
        saga.postpone(reason, now.plus(recoveryPolicy.cancelRetryDelay(attempt)));
        return RecoveryOutcome.CANCEL_POSTPONED;
    }

    private OrderSaga findSaga(Long sagaId) {
        return sagaRepository.findById(sagaId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
    }

    private OrderSaga findSagaForUpdate(Long sagaId) {
        return sagaRepository.findByIdForUpdate(sagaId)
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
    }

}