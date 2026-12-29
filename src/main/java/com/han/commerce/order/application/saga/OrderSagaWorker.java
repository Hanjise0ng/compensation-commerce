package com.han.commerce.order.application.saga;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.order.application.checkout.ApprovedPaymentFinisher;
import com.han.commerce.order.application.compensation.OrderCompensationService;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.application.saga.dto.SagaStepTarget;
import com.han.commerce.order.application.saga.policy.SagaTimingPolicy;
import com.han.commerce.payment.application.dto.PaymentFailure;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.*;
import org.springframework.stereotype.Component;

@Component
public class OrderSagaWorker {

    private final OrderSagaService sagaService;
    private final ApprovedPaymentFinisher paymentFinisher;
    private final OrderCompensationService compensationService;
    private final PaymentCancelCompensator cancelCompensator;
    private final PaymentGateway paymentGateway;
    private final SagaTimingPolicy timingPolicy;
    private final ClockHolder clockHolder;

    public OrderSagaWorker(OrderSagaService sagaService,
                           ApprovedPaymentFinisher paymentFinisher,
                           OrderCompensationService compensationService,
                           PaymentCancelCompensator cancelCompensator,
                           PaymentGateway paymentGateway,
                           SagaTimingPolicy timingPolicy,
                           ClockHolder clockHolder) {
        this.sagaService = sagaService;
        this.paymentFinisher = paymentFinisher;
        this.compensationService = compensationService;
        this.cancelCompensator = cancelCompensator;
        this.paymentGateway = paymentGateway;
        this.timingPolicy = timingPolicy;
        this.clockHolder = clockHolder;
    }

    public SagaStepOutcome runNextStep(Long sagaId) {
        return sagaService.claim(sagaId)
                .map(this::runClaimed)
                .orElse(SagaStepOutcome.SKIPPED);
    }

    private SagaStepOutcome runClaimed(SagaClaim claim) {
        try {
            return runStep(claim);
        } catch (RuntimeException failure) {
            recordFailure(claim, failure);
            throw failure;
        }
    }

    private void recordFailure(SagaClaim claim, RuntimeException failure) {
        try {
            sagaService.recordFailure(claim, "사가 단계 실행 중 오류: " + failure);
        } catch (RuntimeException recordingFailure) {
            failure.addSuppressed(recordingFailure);
        }
    }

    private SagaStepOutcome runStep(SagaClaim claim) {
        SagaStepTarget target = sagaService.loadTarget(claim.sagaId());
        return switch (target.nextStep()) {
            case INQUIRE_PAYMENT -> resolveUnknownPayment(claim, target);
            case CANCEL_PAYMENT -> cancelCompensator.run(claim);
            case NONE -> SagaStepOutcome.SKIPPED;
        };
    }

    private SagaStepOutcome resolveUnknownPayment(SagaClaim claim, SagaStepTarget target) {
        PaymentResult result = paymentGateway.inquire(target.toInquiryRequest());
        return switch (result) {
            case Approved approved -> paymentFinisher.finish(claim, target.orderId(), approved);
            case Declined declined -> compensate(target.orderId(),
                    PaymentFailure.declined(declined.code(), declined.message()));
            case Unknown unknown -> sagaService.postpone(claim, unknown.reason());
            case NotCompleted notCompleted -> resolveNotCompleted(claim, target, notCompleted);
        };
    }

    private SagaStepOutcome resolveNotCompleted(SagaClaim claim, SagaStepTarget target, NotCompleted notCompleted) {
        if (timingPolicy.isNotCompletedExpired(target.sagaStartedAt(), clockHolder.now())) {
            return compensate(target.orderId(), PaymentFailure.notCompleted(notCompleted.reason()));
        }
        return sagaService.postpone(claim, notCompleted.reason());
    }

    private SagaStepOutcome compensate(Long orderId, PaymentFailure failure) {
        return switch (compensationService.compensate(orderId, failure)) {
            case APPLIED -> SagaStepOutcome.COMPENSATED;
            case ALREADY_HANDLED -> SagaStepOutcome.SKIPPED;
        };
    }

}