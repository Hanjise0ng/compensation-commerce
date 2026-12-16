package com.han.commerce.order.application.cancellation;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.cancellation.dto.OrderCancelResult;
import com.han.commerce.order.application.compensation.OrderResourceReleaser;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.payment.application.PaymentService;
import com.han.commerce.payment.application.dto.PaymentFailure;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderCancelService {

    private final OrderRepository orderRepository;
    private final PaymentService paymentService;
    private final OrderResourceReleaser resourceReleaser;
    private final ClockHolder clockHolder;

    public OrderCancelService(OrderRepository orderRepository,
                              PaymentService paymentService,
                              OrderResourceReleaser resourceReleaser,
                              ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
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
        cancelBeforePayment(order);
        return canceled(order);
    }

    private void cancelBeforePayment(Order order) {
        order.cancel(clockHolder.now());
        resourceReleaser.release(order);
        paymentService.fail(order.getId(), PaymentFailure.orderCanceled());
    }

    private OrderCancelResult canceled(Order order) {
        return OrderCancelResult.canceled(order.getOrderNo(), OrderCancelNotice.CANCELED.getMessage());
    }

}