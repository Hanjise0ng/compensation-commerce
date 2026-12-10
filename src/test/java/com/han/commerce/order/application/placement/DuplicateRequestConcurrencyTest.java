package com.han.commerce.order.application.placement;

import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class DuplicateRequestConcurrencyTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private StockJpaRepository stockRepository;

    @Test
    @DisplayName("같은 멱등키의 주문 요청이 동시에 와도 주문은 하나만 만들어지고 둘 다 그 주문을 받는다")
    void sameIdempotencyKeyAtOnce() throws InterruptedException {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        PlaceOrderCommand command = new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), null, 0);

        int threads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        Set<String> orderNos = ConcurrentHashMap.newKeySet();
        AtomicInteger failed = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    orderNos.add(placementFacade.place(command).orderNo());
                } catch (RuntimeException e) {
                    failed.incrementAndGet();
                } finally {
                    done.countDown();
                }
                return null;
            });
        }
        start.countDown();
        boolean finished = done.await(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(finished).isTrue();
        assertThat(failed.get()).isEqualTo(0);
        assertThat(orderNos.size()).isEqualTo(1);
        assertThat(orderRepository.count()).isEqualTo(1L);
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(2);
    }

}