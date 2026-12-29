package com.han.commerce.order.application.checkout;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.common.domain.Money;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.order.application.checkout.dto.ConfirmPaymentCommand;
import com.han.commerce.order.application.checkout.dto.PaymentAttempt;
import com.han.commerce.order.application.saga.dto.SagaClaim;
import com.han.commerce.order.application.saga.policy.SagaTimingPolicy;
import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.payment.application.PaymentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class PaymentAttemptService {

    private final OrderRepository orderRepository;
    private final OrderSagaRepository sagaRepository;
    private final PaymentService paymentService;
    private final SagaTimingPolicy timingPolicy;
    private final ClockHolder clockHolder;

    public PaymentAttemptService(OrderRepository orderRepository,
                                 OrderSagaRepository sagaRepository,
                                 PaymentService paymentService,
                                 SagaTimingPolicy timingPolicy,
                                 ClockHolder clockHolder) {
        this.orderRepository = orderRepository;
        this.sagaRepository = sagaRepository;
        this.paymentService = paymentService;
        this.timingPolicy = timingPolicy;
        this.clockHolder = clockHolder;
    }

    @Transactional
    public PaymentAttempt start(ConfirmPaymentCommand command) {
        Order order = orderRepository.findByOrderNoForUpdate(command.orderNo())
                .orElseThrow(() -> new DomainException(ErrorCode.ORDER_NOT_FOUND, command.orderNo()));

        order.validateOwner(command.memberId());
        order.startPayment(Money.of(command.amount()));

        paymentService.attempt(order.getId(), command.paymentKey());

        LocalDateTime now = clockHolder.now();
        OrderSaga saga = sagaRepository.save(OrderSaga.start(order.getId(), command.paymentKey(), now,
                now.plus(timingPolicy.firstCheckDelay()), now.plus(timingPolicy.claimLease())));

        return new PaymentAttempt(order.getId(), order.getOrderNo(), command.paymentKey(), order.getPayAmount(),
                new SagaClaim(saga.getId(), saga.getClaimSeq()));
    }

}