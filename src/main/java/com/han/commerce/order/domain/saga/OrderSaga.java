package com.han.commerce.order.domain.saga;

import com.han.commerce.common.domain.entity.BaseEntity;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "order_saga")
public class OrderSaga extends BaseEntity {

    private static final int MAX_ERROR_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;

    @Enumerated(EnumType.STRING)
    private SagaType type;

    private String paymentKey;

    @Enumerated(EnumType.STRING)
    private SagaStatus status;

    private int attemptCount;

    private LocalDateTime nextCheckAt;

    private LocalDateTime claimedUntil;

    private long claimSeq;

    private String lastError;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    @Version
    private Long version;

    protected OrderSaga() {
    }

    public static OrderSaga start(Long orderId, String paymentKey, LocalDateTime now,
                                  LocalDateTime firstCheckAt, LocalDateTime claimedUntil) {
        OrderSaga saga = new OrderSaga();
        saga.orderId = orderId;
        saga.type = SagaType.PAYMENT;
        saga.paymentKey = paymentKey;
        saga.status = SagaStatus.STARTED;
        saga.attemptCount = 0;
        saga.startedAt = now;
        saga.nextCheckAt = firstCheckAt;
        saga.claimedUntil = claimedUntil;
        saga.claimSeq = 1;
        return saga;
    }

    public static OrderSaga startRefund(Long orderId, String paymentKey, LocalDateTime now) {
        OrderSaga saga = new OrderSaga();
        saga.orderId = orderId;
        saga.type = SagaType.REFUND;
        saga.paymentKey = paymentKey;
        saga.status = SagaStatus.STARTED;
        saga.attemptCount = 0;
        saga.startedAt = now;
        saga.nextCheckAt = now;
        saga.claimedUntil = null;
        saga.claimSeq = 0;
        return saga;
    }

    public SagaStep nextStep() {
        if (awaitsPaymentCancel()) {
            return SagaStep.CANCEL_PAYMENT;
        }
        if (isInProgress()) {
            return SagaStep.INQUIRE_PAYMENT;
        }
        return SagaStep.NONE;
    }

    public boolean awaitsPaymentCancel() {
        if (isRefund()) {
            return isInProgress();
        }
        return isCompensating();
    }

    public boolean isRefund() {
        return type == SagaType.REFUND;
    }

    public void complete(LocalDateTime now) {
        requireStatus(SagaStatus.STARTED);
        finish(SagaStatus.COMPLETED, now);
    }

    public void compensated(LocalDateTime now) {
        requirePaymentSaga();
        requireActive();
        finish(SagaStatus.COMPENSATED, now);
    }

    public void startCompensation(String reason, LocalDateTime now) {
        requirePaymentSaga();
        requireStatus(SagaStatus.STARTED);
        this.status = SagaStatus.COMPENSATING;
        this.attemptCount = 0;
        this.lastError = truncate(reason);
        this.nextCheckAt = now;
        this.claimedUntil = null;
    }

    public void postpone(String reason, LocalDateTime nextCheckAt) {
        requireActive();
        this.attemptCount++;
        this.lastError = truncate(reason);
        this.nextCheckAt = nextCheckAt;
        this.claimedUntil = null;
    }

    public void giveUp(String reason, LocalDateTime now) {
        requireAwaitingPaymentCancel();
        this.attemptCount++;
        this.lastError = truncate(reason);
        finish(gaveUpStatus(), now);
    }

    private SagaStatus gaveUpStatus() {
        if (isRefund()) {
            return SagaStatus.FAILED;
        }
        return SagaStatus.COMPENSATION_FAILED;
    }

    private void requirePaymentSaga() {
        if (isRefund()) {
            throw new DomainException(ErrorCode.INVALID_SAGA_STATE, "주문 " + orderId + ", 종류 " + type);
        }
    }

    private void requireAwaitingPaymentCancel() {
        if (!awaitsPaymentCancel()) {
            throw new DomainException(ErrorCode.INVALID_SAGA_STATE, "주문 " + orderId + ", 현재 " + status);
        }
    }

    public boolean claim(LocalDateTime now, LocalDateTime until) {
        if (!isActive() || isClaimed(now)) {
            return false;
        }
        this.claimedUntil = until;
        this.claimSeq++;
        return true;
    }

    public boolean isClaimed(LocalDateTime now) {
        return claimedUntil != null && claimedUntil.isAfter(now);
    }

    public boolean holdsClaim(long seq) {
        return claimSeq == seq;
    }

    public boolean isInProgress() {
        return status == SagaStatus.STARTED;
    }

    public boolean isCompensating() {
        return status == SagaStatus.COMPENSATING;
    }

    private boolean isActive() {
        return status == SagaStatus.STARTED || status == SagaStatus.COMPENSATING;
    }

    private void requireActive() {
        if (!isActive()) {
            throw new DomainException(ErrorCode.INVALID_SAGA_STATE, "주문 " + orderId + ", 현재 " + status);
        }
    }

    private void finish(SagaStatus finalStatus, LocalDateTime now) {
        this.status = finalStatus;
        this.finishedAt = now;
        this.nextCheckAt = null;
        this.claimedUntil = null;
    }

    private void requireStatus(SagaStatus expected) {
        if (status != expected) {
            throw new DomainException(ErrorCode.INVALID_SAGA_STATE, "주문 " + orderId + ", 현재 " + status);
        }
    }

    private String truncate(String text) {
        if (text == null || text.length() <= MAX_ERROR_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_ERROR_LENGTH);
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public SagaType getType() {
        return type;
    }

    public String getPaymentKey() {
        return paymentKey;
    }

    public SagaStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public LocalDateTime getNextCheckAt() {
        return nextCheckAt;
    }

    public LocalDateTime getClaimedUntil() {
        return claimedUntil;
    }

    public long getClaimSeq() {
        return claimSeq;
    }

    public String getLastError() {
        return lastError;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public LocalDateTime getFinishedAt() {
        return finishedAt;
    }

}