package com.han.commerce.order.application.recovery;

import com.han.commerce.order.application.checkout.ApprovedPaymentFinisher;
import com.han.commerce.order.application.compensation.OrderCompensationService;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.RecoveryTarget;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.Approved;
import com.han.commerce.payment.application.port.result.Declined;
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

    public PaymentRecoveryService(OrderSagaService sagaService,
                                  ApprovedPaymentFinisher paymentFinisher,
                                  OrderCompensationService compensationService,
                                  PaymentCancelCompensator cancelCompensator,
                                  PaymentGateway paymentGateway) {
        this.sagaService = sagaService;
        this.paymentFinisher = paymentFinisher;
        this.compensationService = compensationService;
        this.cancelCompensator = cancelCompensator;
        this.paymentGateway = paymentGateway;
    }

    public RecoveryOutcome recover(Long sagaId) {
        RecoveryTarget target = sagaService.loadTarget(sagaId);
        return switch (target.sagaStatus()) {
            case STARTED -> resolveUnknownPayment(target);
            case COMPENSATING -> cancelCompensator.run(target.sagaId());
            case COMPLETED, COMPENSATED, COMPENSATION_FAILED -> RecoveryOutcome.SKIPPED;
        };
    }

    private RecoveryOutcome resolveUnknownPayment(RecoveryTarget target) {
        PaymentResult result = paymentGateway.inquire(target.toInquiryRequest());
        return switch (result) {
            case Approved approved -> paymentFinisher.finish(target.orderId(), approved);
            case Declined declined -> compensate(target.orderId(), declined);
            case Unknown unknown -> sagaService.postpone(target.sagaId(), unknown.reason());
        };
    }

    private RecoveryOutcome compensate(Long orderId, Declined declined) {
        return switch (compensationService.compensate(orderId, declined.code(), declined.message())) {
            case APPLIED -> RecoveryOutcome.COMPENSATED;
            case ALREADY_HANDLED -> RecoveryOutcome.SKIPPED;
        };
    }

}