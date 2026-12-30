package com.han.commerce.order.application.saga;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.compensation.PaymentCancelCompensator;
import com.han.commerce.order.application.compensation.PaymentCancelService;
import com.han.commerce.order.application.dto.TransitionOutcome;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.order.domain.saga.SagaStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.order.infrastructure.persistence.OrderSagaJpaRepository;
import com.han.commerce.payment.application.dto.RefundCause;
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
    private OrderSagaWorker sagaWorker;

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
        return sagaRepository.findByTypeAndOrderId(SagaType.PAYMENT, findOrder(placed).getId()).orElseThrow();
    }

    private PlaceOrderResult placeOrderAndTimeout() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willTimeout();
        paymentConfirm.confirm(confirmCommand(placed));
        return placed;
    }

    private PlaceOrderResult placeOrderAndFailToConfirm() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        paymentConfirm.confirm(confirmCommand(placed));
        return placed;
    }

    private void runSagaWorker() {
        for (Long sagaId : sagaService.findDueSagaIds(10)) {
            sagaWorker.runNextStep(sagaId);
        }
    }

    @Test
    @DisplayName("한 워커 실행이 PG 취소를 호출하는 동안 다른 워커 실행이 돌아도 PG 취소는 한 번만 나간다")
    void secondWorkerDoesNotCancelWhileFirstIsCanceling() {
        PlaceOrderResult placed = placeOrderAndFailToConfirm();
        paymentGateway.duringNextCancel(this::runSagaWorker);

        runSagaWorker();

        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
    }

    @Test
    @DisplayName("사가를 맡은 워커가 멈추면 임대가 끝난 뒤 다른 워커 실행이 이어받는다")
    void workerTakesOverAfterLeaseExpires() {
        PlaceOrderResult placed = placeOrderAndFailToConfirm();
        Long sagaId = findSaga(placed).getId();
        SagaClaim stopped = sagaService.claim(sagaId).orElseThrow();

        assertThat(sagaService.findDueSagaIds(10)).isEmpty();
        clock.advance(Duration.ofSeconds(29));
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();
        clock.advance(Duration.ofSeconds(1));
        assertThat(sagaService.findDueSagaIds(10)).hasSize(1);

        runSagaWorker();

        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(findSaga(placed).getClaimSeq()).isEqualTo(stopped.seq() + 1);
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
        assertThat(sagaWorker.runNextStep(sagaId)).isEqualTo(SagaStepOutcome.SKIPPED);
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

        SagaStepOutcome late = sagaService.postpone(stale, "늦게 도착한 응답");

        assertThat(late).isEqualTo(SagaStepOutcome.SKIPPED);
        assertThat(findSaga(placed).getAttemptCount()).isEqualTo(0);
        assertThat(findSaga(placed).isClaimed(clock.now())).isTrue();
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();

        SagaStepOutcome mine = sagaService.postpone(current, "inquiry timeout");

        assertThat(mine).isEqualTo(SagaStepOutcome.POSTPONED);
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
                Money.of(placed.payAmount()), RefundCause.confirmFailed(ErrorCode.PAYMENT_AMOUNT_MISMATCH));

        assertThat(outcome).isEqualTo(TransitionOutcome.ALREADY_HANDLED);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(refundRepository.findByOrderId(saga.getOrderId())).isEmpty();
    }

    @Test
    @DisplayName("사가 워커의 실행이 예외로 끝나면 실패한 시도로 기록하고 선점을 놓는다")
    void workerFailureIsRecordedAndReleased() {
        PlaceOrderResult placed = placeOrderAndTimeout();
        clock.advance(Duration.ofMinutes(1));
        paymentGateway.inquiryWillFindApprovedAmount(placed.payAmount() - 1_000);
        sagaWorker.runNextStep(findSaga(placed).getId());
        paymentGateway.duringNextCancel(() -> {
            throw new IllegalStateException("PG 연결 오류");
        });

        assertThatThrownBy(() -> sagaWorker.runNextStep(findSaga(placed).getId()))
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
        PlaceOrderResult placed = placeOrderAndFailToConfirm();
        Long sagaId = findSaga(placed).getId();
        SagaClaim stale = sagaService.claim(sagaId).orElseThrow();
        clock.advance(Duration.ofSeconds(30));
        sagaService.claim(sagaId).orElseThrow();

        SagaStepOutcome outcome = cancelCompensator.run(stale);

        assertThat(outcome).isEqualTo(SagaStepOutcome.SKIPPED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(0);
    }

}