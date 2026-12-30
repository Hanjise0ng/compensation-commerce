package com.han.commerce.payment.domain.refund;

import com.han.commerce.common.domain.entity.BaseEntity;
import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.common.domain.Money;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "refund")
public class Refund extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;

    private String paymentKey;

    @Embedded
    private Money amount;

    @Enumerated(EnumType.STRING)
    private RefundReason reason;

    private String reasonDetail;

    @Enumerated(EnumType.STRING)
    private RefundStatus status;

    private LocalDateTime requestedAt;

    private LocalDateTime completedAt;

    protected Refund() {
    }

    public static Refund request(Long orderId, String paymentKey, Money amount,
                                 RefundReason reason, String reasonDetail, LocalDateTime now) {
        Refund refund = new Refund();
        refund.orderId = orderId;
        refund.paymentKey = paymentKey;
        refund.amount = amount;
        refund.reason = reason;
        refund.reasonDetail = reasonDetail;
        refund.status = RefundStatus.REQUESTED;
        refund.requestedAt = now;
        return refund;
    }

    public String describeReason() {
        return reason.describe(reasonDetail);
    }

    public void complete(LocalDateTime now) {
        if (status != RefundStatus.REQUESTED) {
            throw new DomainException(ErrorCode.INVALID_REFUND_STATE, "현재 " + status);
        }
        this.status = RefundStatus.COMPLETED;
        this.completedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getPaymentKey() {
        return paymentKey;
    }

    public Money getAmount() {
        return amount;
    }

    public RefundReason getReason() {
        return reason;
    }

    public String getReasonDetail() {
        return reasonDetail;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

}