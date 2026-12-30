package com.han.commerce.order.application.checkout;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.order.application.compensation.PaymentCancelService;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.payment.application.dto.RefundCause;
import com.han.commerce.payment.application.port.result.Approved;
import org.springframework.stereotype.Component;

@Component
public class ApprovedPaymentFinisher {

    private final OrderConfirmService confirmService;
    private final PaymentCancelService cancelService;

    public ApprovedPaymentFinisher(OrderConfirmService confirmService, PaymentCancelService cancelService) {
        this.confirmService = confirmService;
        this.cancelService = cancelService;
    }

    public SagaStepOutcome finish(SagaClaim claim, Long orderId, Approved approved) {
        try {
            return switch (confirmService.confirm(orderId, approved)) {
                case APPLIED -> SagaStepOutcome.CONFIRMED;
                case ALREADY_HANDLED -> SagaStepOutcome.SKIPPED;
            };
        } catch (DomainException ruleViolation) {
            return requestCancel(claim, orderId, approved, ruleViolation);
        }
    }

    private SagaStepOutcome requestCancel(SagaClaim claim, Long orderId, Approved approved,
                                          DomainException ruleViolation) {
        RefundCause cause = RefundCause.confirmFailed(ruleViolation.getErrorCode());
        return switch (cancelService.request(claim, orderId, approved.approvedAmount(), cause)) {
            case APPLIED -> SagaStepOutcome.CANCEL_REQUESTED;
            case ALREADY_HANDLED -> SagaStepOutcome.SKIPPED;
        };
    }

}