package com.han.commerce.order.application.checkout;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.cancellation.OrderCancelService;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmStatus;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.application.saga.OrderSagaWorker;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.order.application.saga.dto.SagaStepOutcome;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.order.infrastructure.persistence.OrderSagaJpaRepository;
import com.han.commerce.payment.application.port.result.Approved;
import com.han.commerce.product.domain.Product;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class PaymentConfirmResultTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderPaymentSaga paymentConfirm;

    @Autowired
    private ApprovedPaymentFinisher paymentFinisher;

    @Autowired
    private PaymentConfirmQueryService queryService;

    @Autowired
    private OrderSagaWorker sagaWorker;

    @Autowired
    private OrderCancelService cancelService;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private OrderSagaJpaRepository sagaRepository;

    private Long memberId;

    private PlaceOrderResult placeOrder() {
        memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        return placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), null, 0));
    }

    private PaymentConfirmResult confirm(PlaceOrderResult placed) {
        return paymentConfirm.confirm(new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1",
                placed.payAmount()));
    }

    private Long orderId(PlaceOrderResult placed) {
        return orderRepository.findByOrderNo(placed.orderNo()).orElseThrow().getId();
    }

    @Test
    @DisplayName("PG가 승인하고 주문이 확정되면 결제 완료로 응답한다")
    void paid() {
        PlaceOrderResult placed = placeOrder();

        PaymentConfirmResult result = confirm(placed);

        assertThat(result.orderNo()).isEqualTo(placed.orderNo());
        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PAID);
        assertThat(result.message()).isNull();
    }

    @Test
    @DisplayName("PG가 거절하면 실패로 응답하고 PG의 거절 사유를 전한다")
    void declined() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willDecline("REJECT_CARD_COMPANY", "한도 초과");

        PaymentConfirmResult result = confirm(placed);

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.FAILED);
        assertThat(result.message()).isEqualTo("한도 초과");
    }

    @Test
    @DisplayName("PG 응답을 받지 못하면 결과를 확인 중이라고 응답한다")
    void unknown() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willTimeout();

        PaymentConfirmResult result = confirm(placed);

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PENDING);
        assertThat(result.message()).isEqualTo(PaymentConfirmNotice.CHECKING.getMessage());
    }

    @Test
    @DisplayName("승인된 결제를 확정하지 못하면 결제 취소를 진행 중이라고 응답한다")
    void cancelInProgress() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);

        PaymentConfirmResult result = confirm(placed);

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PENDING);
        assertThat(result.message()).isEqualTo(PaymentConfirmNotice.CANCELING.getMessage());
    }

    @Test
    @DisplayName("사가 워커가 결제 취소를 끝낸 주문은 실패이고 결제를 취소했다고 알린다")
    void canceledAfterApproval() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willApproveAmount(placed.payAmount() - 1_000);
        confirm(placed);
        Long orderId = orderId(placed);
        sagaWorker.runNextStep(sagaRepository.findByTypeAndOrderId(SagaType.PAYMENT, orderId).orElseThrow().getId());

        PaymentConfirmResult result = queryService.getResult(orderId);

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.FAILED);
        assertThat(result.message()).isEqualTo(PaymentConfirmNotice.CANCELED.getMessage());
    }

    @Test
    @DisplayName("다른 처리가 먼저 확정한 주문에는 물러난 쪽도 결제 완료로 응답한다")
    void answersFromOrderStateWhenAnotherWorkerFinishedFirst() {
        PlaceOrderResult placed = placeOrder();
        paymentGateway.willTimeout();
        confirm(placed);
        Long orderId = orderId(placed);
        Long sagaId = sagaRepository.findByTypeAndOrderId(SagaType.PAYMENT, orderId).orElseThrow().getId();
        paymentGateway.inquiryWillFindApproved();
        clock.advance(Duration.ofMinutes(1));
        sagaWorker.runNextStep(sagaId);

        Approved approved = new Approved("pay-key-1", Money.of(placed.payAmount()), "CARD", clock.now());
        SagaClaim requestClaim = new SagaClaim(sagaId, 1);
        SagaStepOutcome outcome = paymentFinisher.finish(requestClaim, orderId, approved);
        PaymentConfirmResult result = queryService.getResult(orderId);

        assertThat(outcome).isEqualTo(SagaStepOutcome.SKIPPED);
        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PAID);
    }

    @Test
    @DisplayName("결제가 확정된 뒤 취소가 접수된 주문에도 결제 요청에는 결제 완료로 응답한다")
    void paidEvenIfCancelRequestedMeanwhile() {
        PlaceOrderResult placed = placeOrder();
        confirm(placed);
        cancelService.cancel(memberId, placed.orderNo());

        PaymentConfirmResult result = queryService.getResult(orderId(placed));

        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PAID);
    }

    @Test
    @DisplayName("결제가 확정된 뒤 환불까지 끝난 주문에도 결제 요청에는 결제 완료로 응답한다")
    void paidEvenIfRefundedMeanwhile() {
        PlaceOrderResult placed = placeOrder();
        confirm(placed);
        cancelService.cancel(memberId, placed.orderNo());
        Long orderId = orderId(placed);
        sagaWorker.runNextStep(sagaRepository.findByTypeAndOrderId(SagaType.REFUND, orderId).orElseThrow().getId());

        PaymentConfirmResult result = queryService.getResult(orderId);

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(result.status()).isEqualTo(PaymentConfirmStatus.PAID);
    }

    @Test
    @DisplayName("결제 전에 취소한 주문은 결제된 적이 없으므로 결제 결과로 답하지 않는다")
    void canceledBeforePaymentIsNotPaymentResult() {
        PlaceOrderResult placed = placeOrder();
        cancelService.cancel(memberId, placed.orderNo());

        assertErrorCode(() -> queryService.getResult(orderId(placed)), ErrorCode.INVALID_ORDER_STATE);
    }

}