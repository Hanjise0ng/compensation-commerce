package com.han.commerce.order.application.checkout;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.compensation.PaymentCancelService;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.payment.application.port.result.Approved;
import org.springframework.stereotype.Component;

@Component
public class ApprovedPaymentFinisher {

    private final OrderConfirmService confirmService;
    private final PaymentCancelService cancelService;
    private final PaymentCancelCompensator cancelCompensator;

    public ApprovedPaymentFinisher(OrderConfirmService confirmService,
                                   PaymentCancelService cancelService,
                                   PaymentCancelCompensator cancelCompensator) {
        this.confirmService = confirmService;
        this.cancelService = cancelService;
        this.cancelCompensator = cancelCompensator;
    }

    public RecoveryOutcome finish(SagaClaim claim, Long orderId, Approved approved) {
        try {
            return switch (confirmService.confirm(orderId, approved)) {
                case APPLIED -> RecoveryOutcome.CONFIRMED;
                case ALREADY_HANDLED -> RecoveryOutcome.SKIPPED;
            };
        } catch (DomainException ruleViolation) {
            return cancelPayment(claim, orderId, approved, ruleViolation);
        }
    }

    private RecoveryOutcome cancelPayment(SagaClaim claim, Long orderId, Approved approved,
                                          DomainException ruleViolation) {
        String reason = "주문 확정 실패: " + ruleViolation.getErrorCode().name();
        return switch (cancelService.request(claim, orderId, approved.approvedAmount(), reason)) {
            case APPLIED -> cancelCompensator.run(claim);
            case ALREADY_HANDLED -> RecoveryOutcome.SKIPPED;
        };
    }

}