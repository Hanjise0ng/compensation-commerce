package com.han.commerce.order.application.checkout;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.checkout.dto.PaymentConfirmResult;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.order.domain.saga.SagaType;
import com.han.commerce.payment.application.PaymentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentConfirmQueryService {

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final PaymentService paymentService;

    public PaymentConfirmQueryService(OrderRepository orderRepository,
                                      OrderSagaRepository sagaRepository,
                                      PaymentService paymentService) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
    }

    @Transactional(readOnly = true)
    public PaymentConfirmResult getResult(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND));
        String orderNo = order.getOrderNo();
        return switch (order.getStatus()) {
            case PAID, CANCEL_REQUESTED -> PaymentConfirmResult.paid(orderNo);
            case CANCELED -> resultOfCanceledOrder(order);
            case FAILED -> PaymentConfirmResult.failed(orderNo, failureMessage(order));
            case PAYING -> PaymentConfirmResult.pending(orderNo, pendingMessage(order));
            case PENDING, EXPIRED -> throw notPaymentResult(order);
        };
    }

    private PaymentConfirmResult resultOfCanceledOrder(Order order) {
        if (paymentService.wasApproved(order.getId())) {
            return PaymentConfirmResult.paid(order.getOrderNo());
        }
        throw notPaymentResult(order);
    }

    private DomainException notPaymentResult(Order order) {
        return new DomainException(ErrorCode.INVALID_ORDER_STATE,
                order.getOrderNo() + ", 현재 " + order.getStatus());
    }

    private String failureMessage(Order order) {
        if (paymentService.isCanceled(order.getId())) {
            return PaymentConfirmNotice.CANCELED.getMessage();
        }
        return order.getFailureReason();
    }

    private String pendingMessage(Order order) {
        OrderSaga saga = sagaRepository.findByTypeAndOrderId(SagaType.PAYMENT, order.getId())
                .orElseThrow(() -> new DomainException(ErrorCode.SAGA_NOT_FOUND));
        if (saga.isInProgress()) {
            return PaymentConfirmNotice.CHECKING.getMessage();
        }
        return PaymentConfirmNotice.CANCELING.getMessage();
    }

}