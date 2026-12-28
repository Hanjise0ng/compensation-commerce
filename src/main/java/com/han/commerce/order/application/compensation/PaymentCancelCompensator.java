package com.han.commerce.order.application.compensation;

import com.han.commerce.order.application.compensation.dto.CancelTarget;
import com.han.commerce.order.application.recovery.OrderSagaService;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.payment.application.port.PaymentGateway;
import com.han.commerce.payment.application.port.result.CancelFailed;
import com.han.commerce.payment.application.port.result.CancelResult;
import com.han.commerce.payment.application.port.result.Canceled;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class PaymentCancelCompensator {

    private final PaymentCancelService cancelService;
    private final OrderCompensationService compensationService;
    private final OrderSagaService sagaService;
    private final PaymentGateway paymentGateway;

    public PaymentCancelCompensator(PaymentCancelService cancelService,
                                    OrderCompensationService compensationService,
                                    OrderSagaService sagaService,
                                    PaymentGateway paymentGateway) {
        this.cancelService = cancelService;
        this.compensationService = compensationService;
        this.sagaService = sagaService;
        this.paymentGateway = paymentGateway;
    }

    public RecoveryOutcome run(SagaClaim claim) {
        Optional<CancelTarget> found = cancelService.loadTarget(claim);
        if (found.isEmpty()) {
            return RecoveryOutcome.SKIPPED;
        }
        CancelTarget target = found.get();

        CancelResult result = paymentGateway.cancel(target.toCancelRequest());

        return switch (result) {
            case Canceled canceled -> completeCancel(claim, target.orderId(), canceled);
            case CancelFailed failed -> sagaService.recordCancelFailure(claim, failed.reason());
        };
    }

    private RecoveryOutcome completeCancel(SagaClaim claim, Long orderId, Canceled canceled) {
        return switch (compensationService.closeAfterPaymentCancel(orderId, claim.sagaId(), canceled.canceledAt())) {
            case APPLIED -> RecoveryOutcome.CANCELED;
            case ALREADY_HANDLED -> RecoveryOutcome.SKIPPED;
        };
    }

}