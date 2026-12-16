package com.han.commerce.order.application.expiration;

import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.coupon.domain.MemberCouponStatus;
import com.han.commerce.coupon.infrastructure.persistence.MemberCouponJpaRepository;
import com.han.commerce.order.application.checkout.OrderPaymentSaga;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.dto.TransitionOutcome;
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
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class OrderExpirationTest extends IntegrationTestSupport {

    @Autowired
    private OrderPlacementFacade placementFacade;

    @Autowired
    private OrderExpirationService expirationService;

    @Autowired
    private OrderPaymentSaga paymentConfirm;

    @Autowired
    private OrderJpaRepository orderRepository;

    @Autowired
    private StockJpaRepository stockRepository;

    @Autowired
    private MemberCouponJpaRepository memberCouponRepository;

    @Autowired
    private PointWalletJpaRepository pointWalletRepository;

    @Autowired
    private PaymentJpaRepository paymentRepository;

    private Long memberId;
    private Product product;
    private Long memberCouponId;
    private String orderNo;

    private Long placeOrder() {
        memberId = fixtures.member();
        product = fixtures.product("키보드", 10_000, 10);
        memberCouponId = fixtures.fixedCoupon(memberId, 3_000, 10_000, clock.now());
        fixtures.pointWallet(memberId, 5_000);

        PlaceOrderResult result = placementFacade.place(new PlaceOrderCommand(memberId, "key-1",
                List.of(new PlaceOrderCommand.Item(product.getId(), 2)), memberCouponId, 2_000));
        orderNo = result.orderNo();
        return orderRepository.findByOrderNo(orderNo).orElseThrow().getId();
    }

    @Test
    @DisplayName("결제 기한이 지난 주문을 만료하면 재고 예약, 쿠폰, 포인트가 돌아온다")
    void expire() {
        Long orderId = placeOrder();
        clock.advance(Duration.ofMinutes(16));

        assertThat(expirationService.findExpiredOrderIds(50)).containsExactly(orderId);
        assertThat(expirationService.expire(orderId)).isEqualTo(TransitionOutcome.APPLIED);

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(0);
        assertThat(memberCouponRepository.findById(memberCouponId).orElseThrow().getStatus())
                .isEqualTo(MemberCouponStatus.AVAILABLE);
        assertThat(pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance())
                .isEqualTo(Money.of(5_000));
        Payment payment = paymentRepository.findByOrderId(orderId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(PaymentFailureReason.ORDER_EXPIRED);
        assertThat(payment.getFailureCode()).isNull();
        assertThat(expirationService.findExpiredOrderIds(50)).isEmpty();
    }

    @Test
    @DisplayName("결제 기한 전에는 만료 대상이 아니고 만료할 수도 없다")
    void notYetExpired() {
        Long orderId = placeOrder();
        clock.advance(Duration.ofMinutes(14));

        assertThat(expirationService.findExpiredOrderIds(50)).isEmpty();
        assertErrorCode(() -> expirationService.expire(orderId), ErrorCode.ORDER_NOT_EXPIRED);
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(2);
    }

    @Test
    @DisplayName("이미 만료한 주문을 다시 만료하면 아무것도 하지 않는다")
    void expireTwice() {
        Long orderId = placeOrder();
        clock.advance(Duration.ofMinutes(16));
        expirationService.expire(orderId);

        assertThat(expirationService.expire(orderId)).isEqualTo(TransitionOutcome.ALREADY_HANDLED);

        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(0);
        assertThat(pointWalletRepository.findByMemberId(memberId).orElseThrow().getBalance())
                .isEqualTo(Money.of(5_000));
    }

    @Test
    @DisplayName("결제가 진행 중인 주문은 기한이 지나도 만료하지 않는다")
    void doesNotExpireWhilePaying() {
        Long orderId = placeOrder();
        paymentGateway.willTimeout();
        paymentConfirm.confirm(new ConfirmPaymentCommand(memberId, orderNo, "pay-key-1", 15_000));
        clock.advance(Duration.ofMinutes(16));

        assertThat(expirationService.findExpiredOrderIds(50)).isEmpty();
        assertThat(expirationService.expire(orderId)).isEqualTo(TransitionOutcome.ALREADY_HANDLED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAYING);
        assertThat(stockRepository.findByProductId(product.getId()).orElseThrow().getReserved()).isEqualTo(2);
    }

}