package com.han.commerce.order.application.recovery;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.RecoveryTarget;
import com.han.commerce.order.application.recovery.policy.RecoveryPolicy;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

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
        return new RecoveryTarget(saga.getId(), saga.getStatus(), order.getId(), order.getOrderNo(),
                saga.getPaymentKey(), order.getPayAmount());
    }

    @Transactional
    public RecoveryOutcome recordCancelFailure(Long sagaId, String reason) {
        OrderSaga saga = findSagaForUpdate(sagaId);
        if (!saga.isCompensating()) {
            return RecoveryOutcome.SKIPPED;
        }
        LocalDateTime now = clockHolder.now();
        int attempt = saga.getAttemptCount() + 1;
        if (recoveryPolicy.isCancelExhausted(attempt)) {
            saga.giveUp(reason, now);
            return RecoveryOutcome.CANCEL_GAVE_UP;
        }
        saga.postpone(reason, now.plus(recoveryPolicy.cancelRetryDelay(attempt)));
        return RecoveryOutcome.CANCEL_POSTPONED;
    }

    @Transactional
    public RecoveryOutcome postpone(Long sagaId, String reason) {
        OrderSaga saga = findSagaForUpdate(sagaId);
        if (!saga.isInProgress()) {
            return RecoveryOutcome.SKIPPED;
        }
        saga.postpone(reason, clockHolder.now().plus(recoveryPolicy.retryDelay(saga.getAttemptCount() + 1)));
        return RecoveryOutcome.POSTPONED;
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