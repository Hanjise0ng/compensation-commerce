package com.han.commerce.order.application.cancellation;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.PaymentAttemptService;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.payment.infrastructure.persistence.RefundJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.stock.domain.StockHistoryType;
import com.han.commerce.stock.infrastructure.persistence.StockHistoryJpaRepository;
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OrderCancelConcurrencyTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderCancelService cancelService;

    @Autowired
    private PaymentAttemptService attemptService;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private StockJpaRepository stockRepository;

    @Autowired
    private StockHistoryJpaRepository stockHistoryRepository;

    @Autowired
    private OrderPaymentSaga paymentSaga;

    @Autowired
    private RefundJpaRepository refundRepository;

    private Long memberId;
    private Product product;
    private PlaceOrderResult placed;

    private Long placeOrder() {
        memberId = fixtures.member();
        product = fixtures.product("키보드", 10_000, 10);
        placed = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), null, 0));
        return orderRepository.findByOrderNo(placed.orderNo()).orElseThrow().getId();
    }

    private void runTogether(Runnable first, Runnable second, AtomicInteger succeeded, AtomicInteger rejected)
            throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        for (Runnable task : List.of(first, second)) {
            pool.submit(() -> {
                try {
                    start.await();
                    task.run();
                    succeeded.incrementAndGet();
                } catch (DomainException e) {
                    rejected.incrementAndGet();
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
    }

    @Test
    @DisplayName("취소와 결제 시작이 동시에 오면 한쪽만 성공하고 주문과 재고가 그 결과와 맞는다")
    void cancelAndPaymentStartAtOnce() throws InterruptedException {
        Long orderId = placeOrder();
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        runTogether(
                () -> cancelService.cancel(memberId, placed.orderNo()),
                () -> attemptService.start(new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1",
                        placed.payAmount())),
                succeeded, rejected);

        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(1);
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isIn(OrderStatus.CANCELED, OrderStatus.PAYING);
        int expectedReserved = order.isCanceled() ? 0 : 2;
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved())
                .isEqualTo(expectedReserved);
    }

    @Test
    @DisplayName("같은 주문의 취소 요청 2건이 동시에 와도 둘 다 취소 결과를 받고 자원은 한 번만 돌아온다")
    void cancelTwiceAtOnce() throws InterruptedException {
        Long orderId = placeOrder();
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        runTogether(
                () -> cancelService.cancel(memberId, placed.orderNo()),
                () -> cancelService.cancel(memberId, placed.orderNo()),
                succeeded, rejected);

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(rejected.get()).isEqualTo(0);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(0);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RELEASE)).isEqualTo(1L);
    }

    @Test
    @DisplayName("결제를 마친 주문에 취소 두 건이 동시에 와도 둘 다 접수 결과를 받고 환불 요청은 한 건만 생긴다")
    void cancelPaidOrderTwiceAtOnce() throws InterruptedException {
        Long orderId = placeOrder();
        paymentSaga.confirm(new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1", placed.payAmount()));
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        runTogether(
                () -> cancelService.cancel(memberId, placed.orderNo()),
                () -> cancelService.cancel(memberId, placed.orderNo()),
                succeeded, rejected);

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(rejected.get()).isEqualTo(0);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(refundRepository.count()).isEqualTo(1L);
        assertThat(paymentGateway.cancelCount()).isEqualTo(0);
    }

}