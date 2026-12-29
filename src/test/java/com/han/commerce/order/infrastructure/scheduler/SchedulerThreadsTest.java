package com.han.commerce.order.infrastructure.scheduler;

import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "commerce.scheduler.enabled=true",
        "commerce.payment.saga-interval-ms=100",
        "commerce.order.expiration-interval-ms=100"
})
class SchedulerThreadsTest extends IntegrationTestSupport {

    private static final Duration WAIT_LIMIT = Duration.ofSeconds(5);

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderPaymentSaga paymentSaga;

    @Autowired
    private OrderJpaRepository orderRepository;

    private OrderStatus statusOf(String orderNo) {
        return orderRepository.findByOrderNo(orderNo).orElseThrow().getStatus();
    }

    private boolean becomes(String orderNo, OrderStatus expected) throws InterruptedException {
        long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
        while (System.nanoTime() < deadline) {
            if (statusOf(orderNo) == expected) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    @Test
    @DisplayName("사가 워커가 PG 응답을 기다리며 멈춰 있어도 기한이 지난 주문은 만료된다")
    void expirationRunsWhileSagaWorkerWaits() throws InterruptedException {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        PlaceOrderResult paying = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 1)), null, 0));
        PlaceOrderResult waiting = placementFacade.place(new PlaceOrderCommand(memberId, "key-2",
                List.of(new PlaceOrderCommand.Item(product.getId(), 1)), null, 0));
        paymentGateway.willTimeout();
        paymentSaga.confirm(new ConfirmPaymentCommand(memberId, paying.orderNo(), "pay-key-1", paying.payAmount()));
        paymentGateway.inquiryWillTimeout();
        paymentGateway.blockNextInquiry();

        clock.advance(Duration.ofMinutes(2));
        boolean sagaWorkerIsWaiting = paymentGateway.awaitInquiryEntered(WAIT_LIMIT);
        clock.advance(Duration.ofMinutes(14));
        boolean expired = becomes(waiting.orderNo(), OrderStatus.EXPIRED);
        paymentGateway.releaseInquiry();

        assertThat(sagaWorkerIsWaiting).isTrue();
        assertThat(expired).isTrue();
        assertThat(statusOf(paying.orderNo())).isEqualTo(OrderStatus.PAYING);
    }

}