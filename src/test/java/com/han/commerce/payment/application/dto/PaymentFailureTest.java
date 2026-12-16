package com.han.commerce.payment.application.dto;

import com.han.commerce.payment.domain.PaymentFailureReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentFailureTest {

    @Test
    @DisplayName("PG가 거절한 실패에만 PG 코드가 들어간다")
    void onlyDeclinedCarriesPgCode() {
        PaymentFailure declined = PaymentFailure.declined("REJECT_CARD_COMPANY", "한도 초과");
        PaymentFailure notCompleted = PaymentFailure.notCompleted("PG에 결제 기록이 없습니다");
        PaymentFailure canceled = PaymentFailure.orderCanceled();
        PaymentFailure expired = PaymentFailure.orderExpired();

        assertThat(declined.reason()).isEqualTo(PaymentFailureReason.PG_DECLINED);
        assertThat(declined.pgCode()).isEqualTo("REJECT_CARD_COMPANY");
        assertThat(declined.message()).isEqualTo("한도 초과");

        assertThat(notCompleted.reason()).isEqualTo(PaymentFailureReason.NOT_COMPLETED);
        assertThat(notCompleted.pgCode()).isNull();
        assertThat(notCompleted.message()).isEqualTo("PG에 결제 기록이 없습니다");

        assertThat(canceled.reason()).isEqualTo(PaymentFailureReason.ORDER_CANCELED);
        assertThat(canceled.pgCode()).isNull();
        assertThat(canceled.message()).isNull();

        assertThat(expired.reason()).isEqualTo(PaymentFailureReason.ORDER_EXPIRED);
        assertThat(expired.pgCode()).isNull();
        assertThat(expired.message()).isNull();
    }

}