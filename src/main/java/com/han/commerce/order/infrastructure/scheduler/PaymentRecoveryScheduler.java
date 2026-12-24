package com.han.commerce.order.infrastructure.scheduler;

import com.han.commerce.order.application.recovery.OrderSagaService;
import com.han.commerce.order.application.recovery.PaymentRecoveryService;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "commerce.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryScheduler.class);
    private final OrderSagaService sagaService;
    private final PaymentRecoveryService recoveryService;
    private final BatchSize batchSize;

    public PaymentRecoveryScheduler(OrderSagaService sagaService,
                                    PaymentRecoveryService recoveryService,
                                    @Value("${commerce.payment.recovery-batch-size:20}") int batchSize) {
        this.sagaService = sagaService;
        this.recoveryService = recoveryService;
        this.batchSize = new BatchSize(batchSize);
    }

    @Scheduled(fixedDelayString = "${commerce.payment.recovery-interval-ms:10000}")
    public void recoverPayments() {
        for (Long sagaId : sagaService.findDueSagaIds(batchSize.value())) {
            try {
                RecoveryOutcome outcome = recoveryService.recover(sagaId);
                log.info("결제 복구 sagaId={} outcome={}", sagaId, outcome);
            } catch (RuntimeException e) {
                log.warn("결제 복구 실패 sagaId={} reason={}", sagaId, e.getMessage());
            }
        }
    }

}