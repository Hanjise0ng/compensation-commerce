package com.han.commerce.payment.application.dto;

import com.han.commerce.common.domain.error.ErrorCode;
import com.han.commerce.payment.domain.refund.RefundReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RefundCauseTest {

    @Test
    @DisplayName("주문 확정 실패로 환불하면 사유는 분류로, 어긴 규칙은 상세로 나뉘어 담긴다")
    void confirmFailedSeparatesReasonAndDetail() {
        RefundCause cause = RefundCause.confirmFailed(ErrorCode.PAYMENT_AMOUNT_MISMATCH);

        assertThat(cause.reason()).isEqualTo(RefundReason.ORDER_CONFIRM_FAILED);
        assertThat(cause.detail()).isEqualTo("PAYMENT_AMOUNT_MISMATCH");
        assertThat(cause.description()).isEqualTo("주문 확정 실패: PAYMENT_AMOUNT_MISMATCH");
    }

    @Test
    @DisplayName("회원 취소로 환불하면 상세 없이 사유만 담긴다")
    void memberCanceledHasNoDetail() {
        RefundCause cause = RefundCause.memberCanceled();

        assertThat(cause.reason()).isEqualTo(RefundReason.MEMBER_CANCELED);
        assertThat(cause.detail()).isNull();
        assertThat(cause.description()).isEqualTo("회원 주문 취소");
    }

    @Test
    @DisplayName("상세가 없는 사유는 분류의 문장만으로 풀어 쓴다")
    void describeWithoutDetail() {
        assertThat(RefundReason.ORDER_CONFIRM_FAILED.describe(null)).isEqualTo("주문 확정 실패");
    }

}