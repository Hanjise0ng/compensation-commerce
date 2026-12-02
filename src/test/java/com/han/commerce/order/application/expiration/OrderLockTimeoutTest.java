package com.han.commerce.order.application.expiration;

import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderLockTimeoutTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("다른 트랜잭션이 주문 행을 오래 잡고 있으면 끝없이 기다리지 않고 실패한다")
    void givesUpWaitingForLock() throws InterruptedException {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        String orderNo = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 1)), null, 0)).orderNo();
        Long orderId = orderRepository.findByOrderNo(orderNo).orElseThrow().getId();
        clock.advance(Duration.ofMinutes(16));

        ExecutorService holder = Executors.newSingleThreadExecutor();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        holder.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            orderRepository.findByIdForUpdate(orderId);
            locked.countDown();
            awaitQuietly(release);
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        try {
            assertThatThrownBy(() -> expirationService.expire(orderId))
                    .isInstanceOf(PessimisticLockingFailureException.class);
        } finally {
            release.countDown();
            holder.shutdown();
        }
        assertThat(holder.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(expirationService.expire(orderId)).isEqualTo(TransitionOutcome.APPLIED);
    }

    private void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}