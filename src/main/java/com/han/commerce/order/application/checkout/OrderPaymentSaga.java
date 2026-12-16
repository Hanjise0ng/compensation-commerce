package com.han.commerce.order.application.checkout;

import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.checkout.dto.PaymentAttempt;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;
import com.han.commerce.order.application.compensation.OrderCompensationService;
import com.han.commerce.payment.application.dto.PaymentFailure;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.Approved;
import com.han.commerce.payment.application.port.result.Declined;
import com.han.commerce.payment.application.port.result.NotCompleted;
import com.han.commerce.payment.application.port.result.Unknown;
import org.springframework.stereotype.Component;

@Component
public class OrderPaymentSaga {

    private final PaymentAttemptService attemptService;
    private final ApprovedPaymentFinisher paymentFinisher;
    private final OrderCompensationService compensationService;
    private final PaymentConfirmQueryService queryService;
    private final PaymentGateway paymentGateway;

    public OrderPaymentSaga(PaymentAttemptService attemptService,
                            ApprovedPaymentFinisher paymentFinisher,
                            OrderCompensationService compensationService,
                            PaymentConfirmQueryService queryService,
                            PaymentGateway paymentGateway) {
        this.attemptService = attemptService;
        this.paymentFinisher = paymentFinisher;
        this.compensationService = compensationService;
        this.queryService = queryService;
        this.paymentGateway = paymentGateway;
    }

    public PaymentConfirmResult confirm(ConfirmPaymentCommand command) {
        PaymentAttempt attempt = attemptService.start(command);

        switch (paymentGateway.confirm(attempt.toRequest())) {
            case Approved approved -> paymentFinisher.finish(attempt.claim(), attempt.orderId(), approved);
            case Declined declined ->
                    compensationService.compensate(attempt.orderId(),
                            PaymentFailure.declined(declined.code(), declined.message()));
            case Unknown unknown -> { }
            case NotCompleted notCompleted -> { }
        }
        return queryService.getResult(attempt.orderId());
    }

}