package com.han.commerce.order.application.recovery;

import com.han.commerce.common.domain.Money;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.compensation.PaymentCancelService;
import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.application.recovery.dto.RecoveryOutcome;
import com.han.commerce.order.application.recovery.dto.SagaClaim;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.SagaStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.order.infrastructure.persistence.OrderSagaJpaRepository;
import com.han.commerce.payment.infrastructure.persistence.RefundJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SagaClaimTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderPaymentSaga paymentConfirm;

    @Autowired
    private OrderSagaService sagaService;

    @Autowired
    private PaymentRecoveryService recoveryService;

    @Autowired
    private PaymentCancelService cancelService;

    @Autowired
    private PaymentCancelCompensator cancelCompensator;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private OrderSagaJpaRepository sagaRepository;

    @Autowired
    private RefundJpaRepository refundRepository;

    private Long memberId;

    private PlaceOrderResult placeOrder() {
        memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        return placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), null, 0));
    }

    private ConfirmPaymentCommand confirmCommand(PlaceOrderResult placed) {
        return new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1", placed.payAmount());
    }

    private Order findOrder(PlaceOrderResult placed) {
        return orderRepository.findByOrderNo(placed.orderNo()).orElseThrow();
    }

    private OrderSaga findSaga(PlaceOrderResult placed) {
        return sagaRepository.findByOrderId(findOrder(placed).getId()).orElseThrow();
    }

    private PlaceOrderResult placeOrderAndTimeout() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willTimeout();
        paymentConfirm.confirm(confirmCommand(placed));
        return placed;
    }

    private void runRecoveryWorker() {
        for (Long sagaId : sagaService.findDueSagaIds(10)) {
            recoveryService.recover(sagaId);
        }
    }

    @Test
    @DisplayName("요청이 PG 취소를 호출하는 동안 복구 워커가 돌아도 PG 취소는 한 번만 나간다")
    void workerDoesNotCancelWhileRequestIsCanceling() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        paymentGateway.duringNextCancel(this::runRecoveryWorker);

        paymentConfirm.confirm(confirmCommand(placed));

        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
    }

    @Test
    @DisplayName("맡은 쪽이 PG 취소 도중 죽으면 임대가 끝난 뒤 복구 워커가 이어받는다")
    void workerTakesOverAfterLeaseExpires() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        paymentGateway.duringNextCancel(() -> {
            throw new IllegalStateException("서버 중단");
        });

        assertThatThrownBy(() -> paymentConfirm.confirm(confirmCommand(placed)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();

        clock.advance(Duration.ofSeconds(29));
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();

        clock.advance(Duration.ofSeconds(1));
        assertThat(sagaService.findDueSagaIds(10)).hasSize(1);
        runRecoveryWorker();

        assertThat(paymentGateway.cancelCount()).isEqualTo(2);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(findSaga(placed).getClaimSeq()).isEqualTo(2);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
    }

    @Test
    @DisplayName("한 실행자가 맡은 사가는 임대가 끝나기 전까지 다른 실행자가 맡지 못한다")
    void secondClaimIsRejected() {
        PlaceOrderResult placed = placeOrderAndTimeout();
        Long sagaId = findSaga(placed).getId();
        clock.advance(Duration.ofMinutes(1));

        Optional<SagaClaim> first = sagaService.claim(sagaId);
        Optional<SagaClaim> second = sagaService.claim(sagaId);

        assertThat(first).contains(new SagaClaim(sagaId, 2));
        assertThat(second).isEmpty();
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();
        assertThat(recoveryService.recover(sagaId)).isEqualTo(RecoveryOutcome.SKIPPED);
        assertThat(paymentGateway.inquiryCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("임대가 끝난 실행자는 기록을 남기지 못하고 새 실행자의 선점도 풀지 못한다")
    void staleClaimCannotRecordOrRelease() {
        PlaceOrderResult placed = placeOrderAndTimeout();
        Long sagaId = findSaga(placed).getId();
        clock.advance(Duration.ofMinutes(1));
        SagaClaim stale = sagaService.claim(sagaId).orElseThrow();
        clock.advance(Duration.ofSeconds(30));
        SagaClaim current = sagaService.claim(sagaId).orElseThrow();

        RecoveryOutcome late = sagaService.postpone(stale, "늦게 도착한 응답");

        assertThat(late).isEqualTo(RecoveryOutcome.SKIPPED);
        assertThat(findSaga(placed).getAttemptCount()).isEqualTo(0);
        assertThat(findSaga(placed).isClaimed(clock.now())).isTrue();
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();

        RecoveryOutcome mine = sagaService.postpone(current, "inquiry timeout");

        assertThat(mine).isEqualTo(RecoveryOutcome.POSTPONED);
        assertThat(findSaga(placed).getAttemptCount()).isEqualTo(1);
        assertThat(findSaga(placed).isClaimed(clock.now())).isFalse();
    }

    @Test
    @DisplayName("임대가 끝난 실행자는 결제 취소를 시작하지 못한다")
    void staleClaimCannotStartCancel() {
        PlaceOrderResult placed = placeOrderAndTimeout();
        OrderSaga saga = findSaga(placed);
        SagaClaim stale = new SagaClaim(saga.getId(), saga.getClaimSeq());
        clock.advance(Duration.ofMinutes(1));
        sagaService.claim(saga.getId()).orElseThrow();

        TransitionOutcome outcome = cancelService.request(stale, saga.getOrderId(),
                Money.of(placed.payAmount()), "주문 확정 실패");

        assertThat(outcome).isEqualTo(TransitionOutcome.ALREADY_HANDLED);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(refundRepository.findByOrderId(saga.getOrderId())).isEmpty();
    }

    @Test
    @DisplayName("복구 워커의 실행이 예외로 끝나면 실패한 시도로 기록하고 선점을 놓는다")
    void workerFailureIsRecordedAndReleased() {
        PlaceOrderResult placed = placeOrderAndTimeout();
        clock.advance(Duration.ofMinutes(1));
        paymentGateway.inquiryWillFindApprovedAmount(placed.payAmount() - 1_000);
        paymentGateway.duringNextCancel(() -> {
            throw new IllegalStateException("PG 연결 오류");
        });

        assertThatThrownBy(() -> recoveryService.recover(findSaga(placed).getId()))
                .isInstanceOf(IllegalStateException.class);

        OrderSaga saga = findSaga(placed);
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(saga.getAttemptCount()).isEqualTo(1);
        assertThat(saga.getClaimedUntil()).isNull();
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();

        clock.advance(Duration.ofSeconds(10));
        assertThat(sagaService.findDueSagaIds(10)).hasSize(1);
    }

    @Test
    @DisplayName("선점을 잃은 실행자는 PG 취소를 호출하지 않는다")
    void staleClaimDoesNotCallCancel() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        paymentGateway.duringNextCancel(() -> {
            throw new IllegalStateException("서버 중단");
        });
        assertThatThrownBy(() -> paymentConfirm.confirm(confirmCommand(placed)))
                .isInstanceOf(IllegalStateException.class);
        OrderSaga saga = findSaga(placed);
        SagaClaim stale = new SagaClaim(saga.getId(), saga.getClaimSeq());
        clock.advance(Duration.ofSeconds(30));
        sagaService.claim(saga.getId()).orElseThrow();

        RecoveryOutcome outcome = cancelCompensator.run(stale);

        assertThat(outcome).isEqualTo(RecoveryOutcome.SKIPPED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
    }

}