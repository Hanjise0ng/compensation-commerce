package com.han.commerce.order.domain;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class OrderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 11, 12, 0);
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Long MEMBER_ID = 1L;

    private List<OrderItem> items() {
        return List.of(
                OrderItem.of(1L, "키보드", Money.of(10_000), 2),
                OrderItem.of(2L, "마우스", Money.of(5_000), 1));
    }

    private Order pendingOrder() {
        return Order.place("ORD-1", "key-1", MEMBER_ID, items(), 7L,
                Money.of(3_000), Money.of(2_000), NOW, WINDOW);
    }

    private Order payingOrder() {
        Order order = pendingOrder();
        order.startPayment(Money.of(20_000));
        return order;
    }

    private Order paidOrder() {
        Order order = payingOrder();
        order.completePayment(Money.of(20_000), NOW.plusMinutes(1));
        return order;
    }

    @Test
    @DisplayName("주문을 만들면 금액이 계산되고 결제 대기 상태가 된다")
    void place() {
        Order order = pendingOrder();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getTotalAmount()).isEqualTo(Money.of(25_000));
        assertThat(order.getPayAmount()).isEqualTo(Money.of(20_000));
        assertThat(order.getExpiresAt()).isEqualTo(NOW.plusMinutes(15));
        assertThat(order.getItems()).hasSize(2);
        assertThat(order.usesCoupon()).isTrue();
        assertThat(order.usesPoint()).isTrue();
    }

    @Test
    @DisplayName("항목이 없거나 같은 상품이 중복되면 주문할 수 없다")
    void invalidItems() {
        assertErrorCode(() -> Order.place("ORD-1", "key-1", MEMBER_ID, List.of(), null,
                Money.ZERO, Money.ZERO, NOW, WINDOW), ErrorCode.EMPTY_ORDER);

        List<OrderItem> duplicated = List.of(
                OrderItem.of(1L, "키보드", Money.of(10_000), 1),
                OrderItem.of(1L, "키보드", Money.of(10_000), 1));
        assertErrorCode(() -> Order.place("ORD-1", "key-1", MEMBER_ID, duplicated, null,
                Money.ZERO, Money.ZERO, NOW, WINDOW), ErrorCode.DUPLICATE_ORDER_ITEM);
    }

    @Test
    @DisplayName("할인과 포인트의 합은 총액을 넘을 수 없다")
    void discountCannotExceedTotal() {
        assertErrorCode(() -> Order.place("ORD-1", "key-1", MEMBER_ID, items(), null,
                Money.of(20_000), Money.of(5_001), NOW, WINDOW), ErrorCode.INVALID_MONEY);
    }

    @Test
    @DisplayName("본인 주문이 아니면 거절한다")
    void validateOwner() {
        Order order = pendingOrder();

        order.validateOwner(MEMBER_ID);
        assertErrorCode(() -> order.validateOwner(2L), ErrorCode.ORDER_ACCESS_DENIED);
    }

    @Test
    @DisplayName("결제를 시작하면 결제 진행 중 상태가 되고 결제 기한이 사라진다")
    void startPayment() {
        Order order = pendingOrder();

        order.startPayment(Money.of(20_000));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYING);
        assertThat(order.isPaying()).isTrue();
        assertThat(order.getExpiresAt()).isNull();
    }

    @Test
    @DisplayName("금액이 다르면 결제를 시작할 수 없고 주문은 그대로다")
    void startPaymentRejected() {
        Order order = pendingOrder();

        assertErrorCode(() -> order.startPayment(Money.of(100)), ErrorCode.PAYMENT_AMOUNT_MISMATCH);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getExpiresAt()).isEqualTo(NOW.plusMinutes(15));
    }

    @Test
    @DisplayName("결제가 진행 중인 주문은 결제를 다시 시작할 수 없다")
    void cannotStartPaymentTwice() {
        Order order = payingOrder();

        assertErrorCode(() -> order.startPayment(Money.of(20_000)), ErrorCode.PAYMENT_IN_PROGRESS);
    }

    @Test
    @DisplayName("승인 금액이 맞으면 결제 완료가 된다")
    void completePayment() {
        Order order = payingOrder();

        order.completePayment(Money.of(20_000), NOW.plusMinutes(1));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(order.getPaidAt()).isEqualTo(NOW.plusMinutes(1));
    }

    @Test
    @DisplayName("결제를 시작하지 않은 주문은 결제 완료나 실패로 끝낼 수 없다")
    void cannotFinishPaymentThatNeverStarted() {
        Order order = pendingOrder();

        assertErrorCode(() -> order.completePayment(Money.of(20_000), NOW), ErrorCode.INVALID_ORDER_STATE);
        assertErrorCode(() -> order.fail("카드 한도 초과"), ErrorCode.INVALID_ORDER_STATE);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("이미 실패한 주문은 다시 실패 처리하거나 결제 완료할 수 없다")
    void failOnlyOnce() {
        Order order = payingOrder();
        order.fail("카드 한도 초과");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.FAILED);
        assertErrorCode(() -> order.fail("다시"), ErrorCode.INVALID_ORDER_STATE);
        assertErrorCode(() -> order.completePayment(Money.of(20_000), NOW), ErrorCode.INVALID_ORDER_STATE);
    }

    @Test
    @DisplayName("결제 기한이 지나야 만료할 수 있다")
    void expire() {
        Order order = pendingOrder();

        assertErrorCode(() -> order.expire(NOW.plusMinutes(14)), ErrorCode.ORDER_NOT_EXPIRED);

        order.expire(NOW.plusMinutes(15));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(order.getFailureReason()).isNull();
        assertThat(order.getExpiresAt()).isNull();
    }

    @Test
    @DisplayName("결제가 진행 중인 주문은 만료할 수 없다")
    void cannotExpireWhilePaying() {
        Order order = payingOrder();

        assertErrorCode(() -> order.expire(NOW.plusHours(1)), ErrorCode.PAYMENT_IN_PROGRESS);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYING);
    }

    @Test
    @DisplayName("결제 전 주문을 취소하면 취소 상태가 되고 취소 시각이 남으며 결제 기한이 사라진다")
    void cancel() {
        Order order = pendingOrder();

        order.cancel(NOW.plusMinutes(3));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(order.isCanceled()).isTrue();
        assertThat(order.getCanceledAt()).isEqualTo(NOW.plusMinutes(3));
        assertThat(order.getExpiresAt()).isNull();
    }

    @Test
    @DisplayName("결제가 진행 중인 주문은 취소할 수 없다")
    void cannotCancelWhilePaying() {
        Order order = payingOrder();

        assertErrorCode(() -> order.cancel(NOW), ErrorCode.PAYMENT_IN_PROGRESS);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYING);
    }

    @Test
    @DisplayName("실패했거나 만료된 주문, 이미 취소한 주문은 취소할 수 없다")
    void cannotCancelFinishedOrder() {
        Order failed = payingOrder();
        failed.fail("한도 초과");
        Order expired = pendingOrder();
        expired.expire(NOW.plusMinutes(16));
        Order canceled = pendingOrder();
        canceled.cancel(NOW);

        assertErrorCode(() -> failed.cancel(NOW), ErrorCode.ORDER_NOT_CANCELABLE);
        assertErrorCode(() -> expired.cancel(NOW), ErrorCode.ORDER_NOT_CANCELABLE);
        assertErrorCode(() -> canceled.cancel(NOW), ErrorCode.ORDER_NOT_CANCELABLE);
    }

    @Test
    @DisplayName("결제를 마친 주문은 취소를 접수하면 취소 요청 상태가 되고, 취소 시각은 아직 없다")
    void requestCancel() {
        Order order = paidOrder();

        order.requestCancel();

        assertThat(order.isCancelRequested()).isTrue();
        assertThat(order.getCanceledAt()).isNull();
    }

    @Test
    @DisplayName("결제를 마치지 않은 주문에는 결제 후 취소를 접수할 수 없다")
    void cannotRequestCancelUnlessPaid() {
        Order pending = pendingOrder();
        Order paying = payingOrder();
        Order requested = paidOrder();
        requested.requestCancel();

        assertErrorCode(pending::requestCancel, ErrorCode.ORDER_NOT_CANCELABLE);
        assertErrorCode(paying::requestCancel, ErrorCode.PAYMENT_IN_PROGRESS);
        assertErrorCode(requested::requestCancel, ErrorCode.ORDER_NOT_CANCELABLE);
    }

    @Test
    @DisplayName("취소 요청 상태의 주문은 환불이 끝나면 취소로 닫히고 취소 시각이 남는다")
    void completeCancel() {
        Order order = paidOrder();
        order.requestCancel();

        order.completeCancel(NOW.plusMinutes(5));

        assertThat(order.isCanceled()).isTrue();
        assertThat(order.getCanceledAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @Test
    @DisplayName("취소를 접수하지 않은 주문은 취소 완료로 닫을 수 없다")
    void cannotCompleteCancelWithoutRequest() {
        Order paid = paidOrder();

        assertErrorCode(() -> paid.completeCancel(NOW), ErrorCode.INVALID_ORDER_STATE);
        assertThat(paid.isPaid()).isTrue();
    }

    @Test
    @DisplayName("상품별 주문 수량을 상품 ID 순서로 돌려준다")
    void quantityByProductId() {
        Order order = Order.place("ORD-1", "key-1", MEMBER_ID,
                List.of(OrderItem.of(20L, "마우스", Money.of(5_000), 1),
                        OrderItem.of(10L, "키보드", Money.of(10_000), 2)),
                null, Money.ZERO, Money.ZERO, NOW, WINDOW);

        Map<Long, Integer> quantities = order.quantityByProductId();

        assertThat(new ArrayList<>(quantities.keySet())).containsExactly(10L, 20L);
        assertThat(quantities.get(10L)).isEqualTo(2);
        assertThat(quantities.get(20L)).isEqualTo(1);
    }

}