package com.han.commerce.order.application.cancellation;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.cancellation.dto.OrderCancelResult;
import com.han.commerce.order.application.compensation.OrderResourceReleaser;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.payment.application.PaymentService;
import com.han.commerce.payment.application.dto.PaymentFailure;
import com.han.commerce.payment.application.dto.RefundCause;
import com.han.commerce.payment.application.dto.RefundInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class OrderCancelService {

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final PaymentService paymentService;
    private final OrderResourceReleaser resourceReleaser;
    private final ClockHolder clockHolder;

    public OrderCancelService(OrderRepository orderRepository,
                              OrderSagaRepository sagaRepository,
                              PaymentService paymentService,
                              OrderResourceReleaser resourceReleaser,
                              ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
        this.resourceReleaser = resourceReleaser;
        this.clockHolder = clockHolder;
    }

    @Transactional
    public OrderCancelResult cancel(Long memberId, String orderNo) {
        Order order = orderRepository.findByOrderNoForUpdate(orderNo)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND, orderNo));
        order.validateOwner(memberId);
        if (order.isCanceled()) {
            return canceled(order);
        }
        if (order.isCancelRequested()) {
            return requested(order);
        }
        if (order.isPaid()) {
            requestRefund(order);
            return requested(order);
        }
        cancelBeforePayment(order);
        return canceled(order);
    }

    private void cancelBeforePayment(Order order) {
        order.cancel(clockHolder.now());
        resourceReleaser.release(order);
        paymentService.fail(order.getId(), PaymentFailure.orderCanceled());
    }

    private void requestRefund(Order order) {
        LocalDateTime now = clockHolder.now();
        order.requestCancel();
        RefundInfo refund = paymentService.requestFullRefund(order.getId(), RefundCause.memberCanceled(), now);
        sagaRepository.save(OrderSaga.startRefund(order.getId(), refund.paymentKey(), now));
    }

    private OrderCancelResult canceled(Order order) {
        return OrderCancelResult.canceled(order.getOrderNo(), OrderCancelNotice.CANCELED.getMessage());
    }

    private OrderCancelResult requested(Order order) {
        return OrderCancelResult.requested(order.getOrderNo(), OrderCancelNotice.REQUESTED.getMessage());
    }

}