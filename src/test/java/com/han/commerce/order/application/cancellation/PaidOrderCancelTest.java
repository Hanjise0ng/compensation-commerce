package com.han.commerce.order.application.cancellation;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.coupon.domain.MemberCouponStatus;
import com.han.commerce.coupon.infrastructure.persistence.MemberCouponJpaRepository;
import com.han.commerce.order.application.cancellation.dto.OrderCancelResult;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.application.saga.OrderSagaService;
import com.han.commerce.order.application.saga.OrderSagaWorker;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.SagaStatus;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.order.infrastructure.persistence.OrderSagaJpaRepository;
import com.han.commerce.payment.domain.PaymentStatus;
import com.han.commerce.payment.domain.refund.Refund;
import com.han.commerce.payment.domain.refund.RefundReason;
import com.han.commerce.payment.domain.refund.RefundStatus;
import com.han.commerce.payment.infrastructure.persistence.PaymentJpaRepository;
import com.han.commerce.payment.infrastructure.persistence.RefundJpaRepository;
import com.han.commerce.point.infrastructure.persistence.PointWalletJpaRepository;
import com.han.commerce.product.domain.Product;
import com.han.commerce.stock.domain.Stock;
import com.han.commerce.stock.domain.StockHistoryType;
import com.han.commerce.stock.infrastructure.persistence.StockHistoryJpaRepository;
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class PaidOrderCancelTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderPaymentSaga paymentSaga;

    @Autowired
    private OrderCancelService cancelService;

    @Autowired
    private OrderSagaWorker sagaWorker;

    @Autowired
    private OrderSagaService sagaService;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private OrderSagaJpaRepository sagaRepository;

    @Autowired
    private PaymentJpaRepository paymentRepository;

    @Autowired
    private RefundJpaRepository refundRepository;

    @Autowired
    private StockJpaRepository stockRepository;

    @Autowired
    private StockHistoryJpaRepository stockHistoryRepository;

    @Autowired
    private MemberCouponJpaRepository memberCouponRepository;

    @Autowired
    private PointWalletJpaRepository pointWalletRepository;

    private Long memberId;
    private Product product;
    private Long memberCouponId;
    private PlaceOrderResult placed;
    private Long orderId;

    private void placeAndPay(int stockQuantity) {
        memberId = fixtures.member();
        product = fixtures.product("키보드", 10_000, stockQuantity);
        memberCouponId = fixtures.fixedCoupon(memberId, 3_000, 10_000, clock.now());
        fixtures.pointWallet(memberId, 5_000);
        placed = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), memberCouponId, 2_000));
        paymentSaga.confirm(new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1", placed.payAmount()));
        orderId = orderRepository.findByOrderNo(placed.orderNo()).orElseThrow().getId();
    }

    private Order findOrder() {
        return orderRepository.findById(orderId).orElseThrow();
    }

    private OrderSaga findRefundSaga() {
        return sagaRepository.findByTypeAndOrderId(SagaType.REFUND, orderId).orElseThrow();
    }

    private OrderSaga findPaymentSaga() {
        return sagaRepository.findByTypeAndOrderId(SagaType.PAYMENT, orderId).orElseThrow();
    }

    private Refund findRefund() {
        return refundRepository.findByOrderId(orderId).orElseThrow();
    }

    private PaymentStatus paymentStatus() {
        return paymentRepository.findByOrderId(orderId).orElseThrow().getStatus();
    }

    private Stock findStock() {
        return stockRepository.findByProductId(product.getId()).orElseThrow();
    }

    private Money pointBalance() {
        return pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance();
    }

    private MemberCouponStatus couponStatus() {
        return memberCouponRepository.findById(memberCouponId).orElseThrow().getStatus();
    }

    private SagaStepOutcome runWorkerOnce() {
        return sagaWorker.runNextStep(findRefundSaga().getId());
    }

    @Test
    @DisplayName("결제를 마친 주문을 취소하면 접수만 하고, PG 취소를 부르지 않으며 재고와 쿠폰, 포인트는 그대로 둔다")
    void requestOnlyAccepts() {
        placeAndPay(10);

        OrderCancelResult result = cancelService.cancel(memberId, placed.orderNo());

        assertThat(result.status()).isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(result.message()).isEqualTo(OrderCancelNotice.REQUESTED.getMessage());
        assertThat(paymentGateway.cancelCount()).isEqualTo(0);
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(findOrder().getCanceledAt()).isNull();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        Refund refund = findRefund();
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(refund.getAmount()).isEqualTo(Money.of(placed.payAmount()));
        assertThat(refund.getReason()).isEqualTo(RefundReason.MEMBER_CANCELED);
        assertThat(refund.getReasonDetail()).isNull();
        assertThat(findStock().getOnHand()).isEqualTo(8);
        assertThat(couponStatus()).isEqualTo(MemberCouponStatus.USED);
        assertThat(pointBalance()).isEqualTo(Money.of(3_000));
        OrderSaga refundSaga = findRefundSaga();
        assertThat(refundSaga.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(refundSaga.getClaimedUntil()).isNull();
        assertThat(refundSaga.getAttemptCount()).isEqualTo(0);
        assertThat(sagaService.findDueSagaIds(10)).containsExactly(refundSaga.getId());
        OrderSaga paymentSaga = findPaymentSaga();
        assertThat(paymentSaga.getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(paymentSaga.getFinishedAt()).isNotNull();
    }

    @Test
    @DisplayName("접수한 취소는 사가 워커가 PG에 전액 환불을 요청하고, 끝나면 주문을 취소로 닫고 재입고한다")
    void workerRefundsAndCompletes() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        clock.advance(Duration.ofSeconds(10));

        SagaStepOutcome outcome = runWorkerOnce();

        assertThat(outcome).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(paymentGateway.lastCanceledAmount()).isEqualTo(Money.of(placed.payAmount()));
        assertThat(paymentGateway.lastCancelReason()).isEqualTo("회원 주문 취소");
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(findOrder().getCanceledAt()).isEqualTo(clock.now());
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(findRefund().getStatus()).isEqualTo(RefundStatus.COMPLETED);
        assertThat(findStock().getOnHand()).isEqualTo(10);
        assertThat(findStock().getReserved()).isEqualTo(0);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RESTOCK)).isEqualTo(1L);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RELEASE)).isEqualTo(0L);
        assertThat(couponStatus()).isEqualTo(MemberCouponStatus.AVAILABLE);
        assertThat(pointBalance()).isEqualTo(Money.of(5_000));
        assertThat(findRefundSaga().getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(findPaymentSaga().getStatus()).isEqualTo(SagaStatus.COMPLETED);
    }

    @Test
    @DisplayName("접수 직후 서버가 멈춰도 사가가 확인 대상으로 남아 있어 워커가 이어서 환불한다")
    void acceptedCancelSurvivesRestart() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        Long sagaId = findRefundSaga().getId();

        clock.advance(Duration.ofHours(1));

        assertThat(sagaService.findDueSagaIds(10)).containsExactly(sagaId);
        assertThat(sagaWorker.runNextStep(sagaId)).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCELED);
    }

    @Test
    @DisplayName("환불이 끝나기 전에는 취소 중인 주문의 재고를 다른 주문이 가져갈 수 없다")
    void stockIsNotSellableUntilRefunded() {
        placeAndPay(2);
        cancelService.cancel(memberId, placed.orderNo());
        Long other = fixtures.member();
        List<PlaceOrderCommand.Item> oneKeyboard = List.of(new PlaceOrderCommand.Item(product.getId(), 1));

        assertErrorCode(() -> placementFacade.place(new PlaceOrderCommand(other, "key-2", oneKeyboard, null, 0)),
                ErrorCode.OUT_OF_STOCK);

        runWorkerOnce();
        placementFacade.place(new PlaceOrderCommand(other, "key-3", oneKeyboard, null, 0));

        assertThat(findStock().getOnHand()).isEqualTo(2);
        assertThat(findStock().getReserved()).isEqualTo(1);
    }

    @Test
    @DisplayName("PG 환불이 실패하면 주문은 취소 요청 상태로 남고 자원을 돌려주지 않으며, 다음 시도에서 끝낸다")
    void retriesRefundUntilItSucceeds() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        paymentGateway.cancelWillFail("PG 점검 중");

        SagaStepOutcome failed = runWorkerOnce();

        assertThat(failed).isEqualTo(SagaStepOutcome.CANCEL_POSTPONED);
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(findRefund().getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(findStock().getOnHand()).isEqualTo(8);
        assertThat(pointBalance()).isEqualTo(Money.of(3_000));
        assertThat(findRefundSaga().getAttemptCount()).isEqualTo(1);
        assertThat(findRefundSaga().getLastError()).isEqualTo("PG 점검 중");

        clock.advance(Duration.ofSeconds(10));
        paymentGateway.cancelWillSucceed();
        SagaStepOutcome outcome = runWorkerOnce();

        assertThat(outcome).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(2);
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(findStock().getOnHand()).isEqualTo(10);
    }

    @Test
    @DisplayName("PG 환불이 다섯 번 실패하면 사가를 수동 처리 대상으로 넘기고 주문은 취소 요청 상태로 둔다")
    void givesUpAfterFiveFailures() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        paymentGateway.cancelWillFail("PG 점검 중");
        Long sagaId = findRefundSaga().getId();

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThat(sagaWorker.runNextStep(sagaId)).isEqualTo(SagaStepOutcome.CANCEL_POSTPONED);
            clock.advance(Duration.ofMinutes(2));
        }
        SagaStepOutcome last = sagaWorker.runNextStep(sagaId);

        assertThat(last).isEqualTo(SagaStepOutcome.CANCEL_GAVE_UP);
        assertThat(paymentGateway.cancelCount()).isEqualTo(5);
        assertThat(findRefundSaga().getStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(findPaymentSaga().getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(sagaService.findDueSagaIds(10)).isEmpty();
        assertThat(findOrder().getStatus()).isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(findRefund().getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(findStock().getOnHand()).isEqualTo(8);
    }

    @Test
    @DisplayName("취소를 접수한 주문을 다시 취소하면 같은 접수 결과를 돌려주고 환불 요청은 한 건만 남는다")
    void cancelAgainWhileRequested() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());

        OrderCancelResult second = cancelService.cancel(memberId, placed.orderNo());

        assertThat(second.status()).isEqualTo(OrderStatus.CANCEL_REQUESTED);
        assertThat(refundRepository.count()).isEqualTo(1L);
        assertThat(sagaRepository.count()).isEqualTo(2L);
        assertThat(findRefundSaga().getClaimSeq()).isEqualTo(0);
    }

    @Test
    @DisplayName("환불까지 끝난 주문을 다시 취소하면 취소 완료를 돌려주고 PG와 재고를 다시 건드리지 않는다")
    void cancelAgainAfterCompleted() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        runWorkerOnce();

        OrderCancelResult again = cancelService.cancel(memberId, placed.orderNo());

        assertThat(again.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(again.message()).isEqualTo(OrderCancelNotice.CANCELED.getMessage());
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(findStock().getOnHand()).isEqualTo(10);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RESTOCK)).isEqualTo(1L);
    }

    @Test
    @DisplayName("워커가 PG 환불을 호출하는 동안 다른 워커 실행이 돌아도 환불은 한 번만 나가고 재입고도 한 번이다")
    void twoWorkersRefundOnce() {
        placeAndPay(10);
        cancelService.cancel(memberId, placed.orderNo());
        Long sagaId = findRefundSaga().getId();
        paymentGateway.duringNextCancel(() -> sagaWorker.runNextStep(sagaId));

        SagaStepOutcome outcome = sagaWorker.runNextStep(sagaId);

        assertThat(outcome).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(findStock().getOnHand()).isEqualTo(10);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RESTOCK)).isEqualTo(1L);
    }

}