package com.han.commerce.order.application.recovery;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.order.application.checkout.ApprovedPaymentFinisher;
import com.han.commerce.order.application.compensation.OrderCompensationService;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.RecoveryTarget;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.order.application.recovery.policy.RecoveryPolicy;
import com.han.commerce.payment.application.dto.PaymentFailure;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.Approved;
import com.han.commerce.payment.application.port.result.Declined;
import com.han.commerce.payment.application.port.result.NotCompleted;
import com.han.commerce.payment.application.port.result.PaymentResult;
import com.han.commerce.payment.application.port.result.Unknown;
import org.springframework.stereotype.Service;

@Service
public class PaymentRecoveryService {

    private final OrderSagaService sagaService;
    private final ApprovedPaymentFinisher paymentFinisher;
    private final OrderCompensationService compensationService;
    private final PaymentCancelCompensator cancelCompensator;
    private final PaymentGateway paymentGateway;
    private final RecoveryPolicy recoveryPolicy;
    private final ClockHolder clockHolder;

    public PaymentRecoveryService(OrderSagaService sagaService,
                                  ApprovedPaymentFinisher paymentFinisher,
                                  OrderCompensationService compensationService,
                                  PaymentCancelCompensator cancelCompensator,
                                  PaymentGateway paymentGateway,
                                  RecoveryPolicy recoveryPolicy,
                                  ClockHolder clockHolder) {
        this.sagaService = sagaService;
        this.paymentFinisher = paymentFinisher;
        this.compensationService = compensationService;
        this.cancelCompensator = cancelCompensator;
        this.paymentGateway = paymentGateway;
        this.recoveryPolicy = recoveryPolicy;
        this.clockHolder = clockHolder;
    }

    public RecoveryOutcome recover(Long sagaId) {
        return sagaService.claim(sagaId)
                .map(this::recoverClaimed)
                .orElse(RecoveryOutcome.SKIPPED);
    }

    private RecoveryOutcome recoverClaimed(SagaClaim claim) {
        try {
            return recoverByStatus(claim);
        } catch (RuntimeException failure) {
            recordFailure(claim, failure);
            throw failure;
        }
    }

    private void recordFailure(SagaClaim claim, RuntimeException failure) {
        try {
            sagaService.recordFailure(claim, "복구 중 오류: " + failure);
        } catch (RuntimeException recordingFailure) {
            failure.addSuppressed(recordingFailure);
        }
    }

    private RecoveryOutcome recoverByStatus(SagaClaim claim) {
        RecoveryTarget target = sagaService.loadTarget(claim.sagaId());
        return switch (target.sagaStatus()) {
            case STARTED -> resolveUnknownPayment(claim, target);
            case COMPENSATING -> cancelCompensator.run(claim);
            case COMPLETED, COMPENSATED, COMPENSATION_FAILED, FAILED -> RecoveryOutcome.SKIPPED;
        };
    }

    private RecoveryOutcome resolveUnknownPayment(SagaClaim claim, RecoveryTarget target) {
        PaymentResult result = paymentGateway.inquire(target.toInquiryRequest());
        return switch (result) {
            case Approved approved -> paymentFinisher.finish(claim, target.orderId(), approved);
            case Declined declined -> compensate(target.orderId(),
                    PaymentFailure.declined(declined.code(), declined.message()));
            case Unknown unknown -> sagaService.postpone(claim, unknown.reason());
            case NotCompleted notCompleted -> resolveNotCompleted(claim, target, notCompleted);
        };
    }

    private RecoveryOutcome resolveNotCompleted(SagaClaim claim, RecoveryTarget target, NotCompleted notCompleted) {
        if (recoveryPolicy.isNotCompletedExpired(target.sagaStartedAt(), clockHolder.now())) {
            return compensate(target.orderId(), PaymentFailure.notCompleted(notCompleted.reason()));
        }
        return sagaService.postpone(claim, notCompleted.reason());
    }

    private RecoveryOutcome compensate(Long orderId, PaymentFailure failure) {
        return switch (compensationService.compensate(orderId, failure)) {
            case APPLIED -> RecoveryOutcome.COMPENSATED;
            case ALREADY_HANDLED -> RecoveryOutcome.SKIPPED;
        };
    }

}