package com.han.commerce.order.infrastructure.scheduler;

import com.han.commerce.order.application.saga.OrderSagaService;
import com.han.commerce.order.application.saga.OrderSagaWorker;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "commerce.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class OrderSagaScheduler {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaScheduler.class);
    private final OrderSagaService sagaService;
    private final OrderSagaWorker sagaWorker;
    private final BatchSize batchSize;

    public OrderSagaScheduler(OrderSagaService sagaService,
                              OrderSagaWorker sagaWorker,
                              @Value("${commerce.payment.saga-batch-size:20}") int batchSize) {
        this.sagaService = sagaService;
        this.sagaWorker = sagaWorker;
        this.batchSize = new BatchSize(batchSize);
    }

    @Scheduled(fixedDelayString = "${commerce.payment.saga-interval-ms:10000}")
    public void runDueSagas() {
        for (Long sagaId : sagaService.findDueSagaIds(batchSize.value())) {
            try {
                SagaStepOutcome outcome = sagaWorker.runNextStep(sagaId);
                log.info("사가 처리 sagaId={} outcome={}", sagaId, outcome);
            } catch (RuntimeException e) {
                log.warn("사가 처리 실패 sagaId={} reason={}", sagaId, e.getMessage());
            }
        }
    }

}