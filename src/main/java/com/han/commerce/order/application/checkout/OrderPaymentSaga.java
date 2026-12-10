package com.han.commerce.order.application.checkout;

import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.checkout.dto.PaymentAttempt;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;
import com.han.commerce.order.application.compensation.OrderCompensationService;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.Approved;
import com.han.commerce.payment.application.port.result.Declined;
import com.han.commerce.payment.application.port.result.NotCompleted;
import com.han.commerce.payment.application.port.result.PaymentResult;
import com.han.commerce.payment.application.port.result.Unknown;
import org.springframework.stereotype.Component;

@Component
public class OrderPaymentSaga {

    private final PaymentAttemptService attemptService;
    private final ApprovedPaymentFinisher paymentFinisher;
    private final OrderCompensationService compensationService;
    private final PaymentGateway paymentGateway;

    public OrderPaymentSaga(PaymentAttemptService attemptService,
                            ApprovedPaymentFinisher paymentFinisher,
                            OrderCompensationService compensationService,
                            PaymentGateway paymentGateway) {
        this.attemptService = attemptService;
        this.paymentFinisher = paymentFinisher;
        this.compensationService = compensationService;
        this.paymentGateway = paymentGateway;
    }

    public PaymentConfirmResult confirm(ConfirmPaymentCommand command) {
        PaymentAttempt attempt = attemptService.start(command);

        PaymentResult result = paymentGateway.confirm(attempt.toRequest());

        return switch (result) {
            case Approved approved -> toResult(attempt, paymentFinisher.finish(attempt.claim(), attempt.orderId(), approved));
            case Declined declined -> {
                compensationService.compensate(attempt.orderId(), declined.code(), declined.message());
                yield PaymentConfirmResult.failed(attempt.orderNo(), declined.message());
            }
            case Unknown unknown ->
                    PaymentConfirmResult.pending(attempt.orderNo(), PaymentConfirmNotice.CHECKING.getMessage());
            case NotCompleted notCompleted ->
                    PaymentConfirmResult.pending(attempt.orderNo(), PaymentConfirmNotice.CHECKING.getMessage());
        };
    }

    private PaymentConfirmResult toResult(PaymentAttempt attempt, RecoveryOutcome outcome) {
        return switch (outcome) {
            case CONFIRMED -> PaymentConfirmResult.paid(attempt.orderNo());
            case CANCELED -> PaymentConfirmResult.failed(attempt.orderNo(),
                    PaymentConfirmNotice.CANCELED.getMessage());
            case CANCEL_POSTPONED, CANCEL_GAVE_UP -> PaymentConfirmResult.pending(attempt.orderNo(),
                    PaymentConfirmNotice.CANCELING.getMessage());
            default -> PaymentConfirmResult.pending(attempt.orderNo(), PaymentConfirmNotice.CHECKING.getMessage());
        };
    }

}