package com.han.commerce.order.application.cancellation;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.coupon.domain.MemberCouponStatus;
import com.han.commerce.coupon.infrastructure.persistence.MemberCouponJpaRepository;
import com.han.commerce.order.application.cancellation.dto.OrderCancelResult;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.expiration.OrderExpirationService;
import com.han.commerce.order.application.placement.OrderPlacementFacade;
import com.han.commerce.order.application.placement.dto.PlaceOrderCommand;
import com.han.commerce.order.application.placement.dto.PlaceOrderResult;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderStatus;
import com.han.commerce.order.infrastructure.persistence.OrderJpaRepository;
import com.han.commerce.payment.domain.Payment;
import com.han.commerce.payment.domain.PaymentFailureReason;
import com.han.commerce.payment.domain.PaymentStatus;
import com.han.commerce.payment.infrastructure.persistence.PaymentJpaRepository;
import com.han.commerce.point.infrastructure.persistence.PointWalletJpaRepository;
import com.han.commerce.product.domain.Product;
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

class OrderCancelTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderCancelService cancelService;

    @Autowired
    private OrderPaymentSaga paymentSaga;

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private StockJpaRepository stockRepository;

    @Autowired
    private StockHistoryJpaRepository stockHistoryRepository;

    @Autowired
    private MemberCouponJpaRepository memberCouponRepository;

    @Autowired
    private PointWalletJpaRepository pointWalletRepository;

    @Autowired
    private PaymentJpaRepository paymentRepository;

    private Long memberId;
    private Product product;
    private Long memberCouponId;
    private PlaceOrderResult placed;

    private Long placeOrder() {
        memberId = fixtures.member();
        product = fixtures.product("키보드", 10_000, 10);
        memberCouponId = fixtures.fixedCoupon(memberId, 3_000, 10_000, clock.now());
        fixtures.pointWallet(memberId, 5_000);
        placed = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), memberCouponId, 2_000));
        return orderRepository.findByOrderNo(placed.orderNo()).orElseThrow().getId();
    }

    private ConfirmPaymentCommand confirmCommand() {
        return new ConfirmPaymentCommand(memberId, placed.orderNo(), "pay-key-1", placed.payAmount());
    }

    private int reserved() {
        return stockRepository.findByProductId(product.getId()).orElseThrow().getReserved();
    }

    @Test
    @DisplayName("결제 전 주문을 취소하면 재고 예약, 쿠폰, 포인트가 돌아오고 결제 건이 닫힌다")
    void cancelBeforePayment() {
        Long orderId = placeOrder();
        clock.advance(Duration.ofMinutes(3));

        OrderCancelResult result = cancelService.cancel(memberId, placed.orderNo());

        assertThat(result.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(result.message()).isEqualTo(OrderCancelNotice.CANCELED.getMessage());
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(order.getCanceledAt()).isEqualTo(clock.now());
        assertThat(reserved()).isEqualTo(0);
        assertThat(memberCouponRepository.findById(memberCouponId).orElseThrow().getStatus())
                .isEqualTo(MemberCouponStatus.AVAILABLE);
        assertThat(pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance())
                .isEqualTo(Money.of(5_000));
        Payment payment = paymentRepository.findByOrderId(orderId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(PaymentFailureReason.ORDER_CANCELED);
        assertThat(payment.getFailureCode()).isNull();
        assertThat(paymentGateway.callCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("이미 취소한 주문을 다시 취소하면 같은 결과를 돌려주고 자원을 두 번 돌려주지 않는다")
    void cancelTwice() {
        Long orderId = placeOrder();
        cancelService.cancel(memberId, placed.orderNo());

        OrderCancelResult second = cancelService.cancel(memberId, placed.orderNo());

        assertThat(second.status()).isEqualTo(OrderStatus.CANCELED);
        assertThat(stockHistoryRepository.countByOrderIdAndType(orderId, StockHistoryType.RELEASE)).isEqualTo(1L);
        assertThat(pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance())
                .isEqualTo(Money.of(5_000));
    }

    @Test
    @DisplayName("결제가 진행 중인 주문은 취소할 수 없고 자원은 그대로다")
    void cannotCancelWhilePaying() {
        Long orderId = placeOrder();
        paymentGateway.willTimeout();
        paymentSaga.confirm(confirmCommand());

        assertErrorCode(() -> cancelService.cancel(memberId, placed.orderNo()), ErrorCode.PAYMENT_IN_PROGRESS);

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAYING);
        assertThat(reserved()).isEqualTo(2);
    }

    @Test
    @DisplayName("결제가 거절돼 실패한 주문은 취소할 수 없다")
    void cannotCancelFailedOrder() {
        placeOrder();
        paymentGateway.willDecline("REJECT_CARD_COMPANY", "한도 초과");
        paymentSaga.confirm(confirmCommand());

        assertErrorCode(() -> cancelService.cancel(memberId, placed.orderNo()), ErrorCode.ORDER_NOT_CANCELABLE);
    }

    @Test
    @DisplayName("만료된 주문은 취소할 수 없다")
    void cannotCancelExpiredOrder() {
        Long orderId = placeOrder();
        clock.advance(Duration.ofMinutes(16));
        expirationService.expire(orderId);

        assertErrorCode(() -> cancelService.cancel(memberId, placed.orderNo()), ErrorCode.ORDER_NOT_CANCELABLE);
    }

    @Test
    @DisplayName("다른 회원의 주문은 취소할 수 없다")
    void cannotCancelOthersOrder() {
        Long orderId = placeOrder();
        Long other = fixtures.member();

        assertErrorCode(() -> cancelService.cancel(other, placed.orderNo()), ErrorCode.ORDER_ACCESS_DENIED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(reserved()).isEqualTo(2);
    }

    @Test
    @DisplayName("없는 주문번호로 취소하면 주문을 찾을 수 없다고 답한다")
    void cannotCancelUnknownOrder() {
        Long member = fixtures.member();

        assertErrorCode(() -> cancelService.cancel(member, "ORD-NOT-EXIST"), ErrorCode.ORDER_NOT_FOUND);
    }

}