package com.han.commerce.payment.domain;

import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.common.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class PaymentTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 11, 12, 0);

    @Test
    @DisplayName("결제는 READY로 시작해 승인된다")
    void approve() {
        Payment payment = Payment.ready(100L, Money.of(20_000));

        payment.attempt("pay-key-1");
        payment.approve("CARD", NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getPaymentKey()).isEqualTo("pay-key-1");
        assertThat(payment.getApprovedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("실패한 결제는 승인할 수 없다")
    void cannotApproveAfterFail() {
        Payment payment = Payment.ready(100L, Money.of(20_000));
        payment.fail(PaymentFailureReason.PG_DECLINED, "REJECT_CARD", "한도 초과");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertErrorCode(() -> payment.approve("CARD", NOW), ErrorCode.INVALID_PAYMENT_STATE);
    }

    @Test
    @DisplayName("실패한 결제에는 실패 사유가 남고, PG가 준 코드는 따로 남는다")
    void failRecordsReason() {
        Payment declined = Payment.ready(100L, Money.of(20_000));
        declined.fail(PaymentFailureReason.PG_DECLINED, "REJECT_CARD", "한도 초과");

        assertThat(declined.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(declined.getFailureReason()).isEqualTo(PaymentFailureReason.PG_DECLINED);
        assertThat(declined.getFailureCode()).isEqualTo("REJECT_CARD");

        Payment expired = Payment.ready(101L, Money.of(20_000));
        expired.fail(PaymentFailureReason.ORDER_EXPIRED, null, null);

        assertThat(expired.getFailureReason()).isEqualTo(PaymentFailureReason.ORDER_EXPIRED);
        assertThat(expired.getFailureCode()).isNull();
    }

    @Test
    @DisplayName("READY와 APPROVED 결제만 취소할 수 있다")
    void cancel() {
        Payment approved = Payment.ready(100L, Money.of(20_000));
        approved.approve("CARD", NOW);
        approved.cancel(NOW.plusMinutes(1));
        assertThat(approved.getStatus()).isEqualTo(PaymentStatus.CANCELED);

        Payment failed = Payment.ready(101L, Money.of(20_000));
        failed.fail(PaymentFailureReason.PG_DECLINED, "REJECT_CARD", "한도 초과");
        assertErrorCode(() -> failed.cancel(NOW), ErrorCode.INVALID_PAYMENT_STATE);
    }

    @Test
    @DisplayName("승인된 적이 있는 결제 건은 취소된 뒤에도 승인된 적이 있다고 답한다")
    void wasApproved() {
        Payment approvedThenCanceled = Payment.ready(100L, Money.of(20_000));
        approvedThenCanceled.approve("CARD", NOW);
        approvedThenCanceled.cancel(NOW.plusMinutes(1));
        Payment canceledWithoutApproval = Payment.ready(101L, Money.of(20_000));
        canceledWithoutApproval.cancel(NOW);
        Payment failed = Payment.ready(102L, Money.of(20_000));
        failed.fail(PaymentFailureReason.ORDER_CANCELED, null, null);

        assertThat(approvedThenCanceled.wasApproved()).isTrue();
        assertThat(canceledWithoutApproval.wasApproved()).isFalse();
        assertThat(failed.wasApproved()).isFalse();
    }

    @Test
    @DisplayName("승인된 결제 건만 환불을 요청할 수 있다")
    void validateRefundable() {
        Payment approved = Payment.ready(100L, Money.of(20_000));
        approved.approve("CARD", NOW);
        Payment ready = Payment.ready(101L, Money.of(20_000));
        Payment canceled = Payment.ready(102L, Money.of(20_000));
        canceled.approve("CARD", NOW);
        canceled.cancel(NOW.plusMinutes(1));

        approved.validateRefundable();

        assertErrorCode(ready::validateRefundable, ErrorCode.INVALID_PAYMENT_STATE);
        assertErrorCode(canceled::validateRefundable, ErrorCode.INVALID_PAYMENT_STATE);
    }

}