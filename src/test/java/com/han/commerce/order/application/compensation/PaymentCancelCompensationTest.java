package com.han.commerce.order.application.compensation;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.coupon.domain.MemberCouponStatus;
import com.han.commerce.coupon.infrastructure.persistence.MemberCouponJpaRepository;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.saga.OrderSagaService;
import com.han.commerce.order.application.checkout.PaymentConfirmNotice;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmStatus;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.application.saga.OrderSagaWorker;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.domain.saga.SagaStatus;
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
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCancelCompensationTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderPaymentSaga paymentConfirm;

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
    private MemberCouponJpaRepository memberCouponRepository;

    @Autowired
    private PointWalletJpaRepository pointWalletRepository;

    private Long memberId;
    private Product product;
    private Long memberCouponId;

    private PlaceOrderResult placeOrder() {
        memberId = fixtures.member();
        product = fixtures.product("키보드", 10_000, 10);
        memberCouponId = fixtures.fixedCoupon(memberId, 3_000, 10_000, clock.now());
        fixtures.pointWallet(memberId, 5_000);
        return placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), memberCouponId, 2_000));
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

    private Refund findRefund(PlaceOrderResult placed) {
        return refundRepository.findByOrderId(findOrder(placed).getId()).orElseThrow();
    }

    private PaymentStatus paymentStatus(PlaceOrderResult placed) {
        return paymentRepository.findByOrderId(findOrder(placed).getId()).orElseThrow().getStatus();
    }

    private Stock findStock() {
        return stockRepository.findByProductId(product.getId()).orElseThrow();
    }

    private PlaceOrderResult placeOrderAndFailToConfirm() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        paymentConfirm.confirm(confirmCommand(placed));
        return placed;
    }

    @Test
    @DisplayName("PG는 승인했는데 주문 확정이 실패하면 요청은 결제 취소를 기록만 하고 PG 취소를 부르지 않는다")
    void requestOnlyRecordsCancel() {
        PlaceOrderResult placed = placeOrder();
        long approvedAmount = placed.payAmount() - 1_000;
        paymentGateway.willApproveAmount(approvedAmount);

        PaymentConfirmResult result = paymentConfirm.confirm(confirmCommand(placed));

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PENDING);
        assertThat(result.message()).isEqualTo(PaymentConfirmNotice.CANCELING.getMessage());
        assertThat(paymentGateway.cancelCount()).isEqualTo(0);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.PAYING);
        assertThat(paymentStatus(placed)).isEqualTo(PaymentStatus.READY);
        Refund refund = findRefund(placed);
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(refund.getAmount()).isEqualTo(Money.of(approvedAmount));
        assertThat(refund.getReason()).isEqualTo(RefundReason.ORDER_CONFIRM_FAILED);
        assertThat(refund.getReasonDetail()).isEqualTo(ErrorCode.PAYMENT_AMOUNT_MISMATCH.name());
        assertThat(findStock().getReserved()).isEqualTo(2);
        OrderSaga saga = findSaga(placed);
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(saga.getClaimedUntil()).isNull();
        assertThat(saga.getAttemptCount()).isEqualTo(0);
        assertThat(sagaService.findDueSagaIds(10)).containsExactly(saga.getId());
    }

    @Test
    @DisplayName("기록된 결제 취소는 사가 워커가 PG에 요청하고, 취소되면 주문을 실패로 닫고 자원을 돌려준다")
    void workerCancelsAndCompensates() {
        PlaceOrderResult placed = placeOrderAndFailToConfirm();

        SagaStepOutcome outcome = sagaWorker.runNextStep(findSaga(placed).getId());

        assertThat(outcome).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(paymentGateway.lastCanceledAmount()).isEqualTo(Money.of(placed.payAmount() - 1_000));
        assertThat(paymentGateway.lastCancelReason()).isEqualTo("주문 확정 실패: PAYMENT_AMOUNT_MISMATCH");
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(paymentStatus(placed)).isEqualTo(PaymentStatus.CANCELED);
        assertThat(findRefund(placed).getStatus()).isEqualTo(RefundStatus.COMPLETED);
        assertThat(findStock().getOnHand()).isEqualTo(10);
        assertThat(findStock().getReserved()).isEqualTo(0);
        assertThat(memberCouponRepository.findById(memberCouponId).orElseThrow().getStatus())
                .isEqualTo(MemberCouponStatus.AVAILABLE);
        assertThat(pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance())
                .isEqualTo(Money.of(5_000));
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @Test
    @DisplayName("사가 워커가 승인을 확인했지만 확정할 수 없으면 취소를 기록하고, 다음 실행에서 PG에 취소를 요청한다")
    void workerRecordsThenCancelsOnNextRun() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willTimeout();
        paymentConfirm.confirm(confirmCommand(placed));
        clock.advance(Duration.ofMinutes(1));
        paymentGateway.inquiryWillFindApprovedAmount(placed.payAmount() - 1_000);
        Long sagaId = findSaga(placed).getId();

        SagaStepOutcome first = sagaWorker.runNextStep(sagaId);

        assertThat(first).isEqualTo(SagaStepOutcome.CANCEL_REQUESTED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(0);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(sagaService.findDueSagaIds(10)).containsExactly(sagaId);

        SagaStepOutcome second = sagaWorker.runNextStep(sagaId);

        assertThat(second).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(1);
        assertThat(paymentGateway.inquiryCount()).isEqualTo(1);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(paymentStatus(placed)).isEqualTo(PaymentStatus.CANCELED);
        assertThat(findStock().getReserved()).isEqualTo(0);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

    @Test
    @DisplayName("PG 취소가 실패하면 주문과 자원을 그대로 두고, 다음 시도에서 취소되면 마무리한다")
    void retriesCancelUntilItSucceeds() {
        PlaceOrderResult placed = placeOrderAndFailToConfirm();
        paymentGateway.cancelWillFail("PG 점검 중");
        Long sagaId = findSaga(placed).getId();

        SagaStepOutcome failed = sagaWorker.runNextStep(sagaId);

        assertThat(failed).isEqualTo(SagaStepOutcome.CANCEL_POSTPONED);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.PAYING);
        assertThat(paymentStatus(placed)).isEqualTo(PaymentStatus.READY);
        assertThat(findRefund(placed).getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(findStock().getReserved()).isEqualTo(2);
        OrderSaga saga = findSaga(placed);
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(saga.getAttemptCount()).isEqualTo(1);
        assertThat(saga.getLastError()).isEqualTo("PG 점검 중");

        clock.advance(Duration.ofSeconds(10));
        paymentGateway.cancelWillSucceed();
        SagaStepOutcome outcome = sagaWorker.runNextStep(sagaId);

        assertThat(outcome).isEqualTo(SagaStepOutcome.CANCELED);
        assertThat(paymentGateway.cancelCount()).isEqualTo(2);
        assertThat(paymentGateway.inquiryCount()).isEqualTo(0);
        assertThat(findOrder(placed).getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(findRefund(placed).getStatus()).isEqualTo(RefundStatus.COMPLETED);
        assertThat(findStock().getReserved()).isEqualTo(0);
        assertThat(findSaga(placed).getStatus()).isEqualTo(SagaStatus.COMPENSATED);
    }

}