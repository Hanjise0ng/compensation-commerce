package com.han.commerce.order.domain.saga;

import com.han.commerce.common.domain.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static com.han.commerce.support.DomainAssertions.assertErrorCode;
import static org.assertj.core.api.Assertions.assertThat;

class OrderSagaTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 11, 12, 0);

    private OrderSaga startedSaga() {
        return OrderSaga.start(1L, "pay-key-1", NOW, NOW.plusMinutes(1), NOW.plusSeconds(30));
    }

    @Test
    @DisplayName("사가를 시작하면 진행 중 상태이고 첫 확인 시각이 정해진다")
    void start() {
        OrderSaga saga = startedSaga();

        assertThat(saga.getType()).isEqualTo(SagaType.PAYMENT);
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(saga.isInProgress()).isTrue();
        assertThat(saga.getAttemptCount()).isEqualTo(0);
        assertThat(saga.getNextCheckAt()).isEqualTo(NOW.plusMinutes(1));
    }

    @Test
    @DisplayName("사가는 만든 쪽이 맡은 채로 시작한다")
    void startsClaimed() {
        OrderSaga saga = startedSaga();

        assertThat(saga.isClaimed(NOW)).isTrue();
        assertThat(saga.getClaimedUntil()).isEqualTo(NOW.plusSeconds(30));
        assertThat(saga.getClaimSeq()).isEqualTo(1);
        assertThat(saga.holdsClaim(1)).isTrue();
    }

    @Test
    @DisplayName("맡은 쪽이 있는 동안에는 다른 쪽이 맡을 수 없다")
    void cannotClaimWhileClaimed() {
        OrderSaga saga = startedSaga();

        boolean claimed = saga.claim(NOW.plusSeconds(29), NOW.plusSeconds(59));

        assertThat(claimed).isFalse();
        assertThat(saga.getClaimSeq()).isEqualTo(1);
        assertThat(saga.getClaimedUntil()).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    @DisplayName("임대가 끝나면 다른 쪽이 맡고 번호가 오른다. 이전 번호는 더 이상 주인이 아니다")
    void claimAfterLeaseExpires() {
        OrderSaga saga = startedSaga();

        boolean claimed = saga.claim(NOW.plusSeconds(30), NOW.plusSeconds(60));

        assertThat(claimed).isTrue();
        assertThat(saga.getClaimSeq()).isEqualTo(2);
        assertThat(saga.getClaimedUntil()).isEqualTo(NOW.plusSeconds(60));
        assertThat(saga.holdsClaim(1)).isFalse();
        assertThat(saga.holdsClaim(2)).isTrue();
    }

    @Test
    @DisplayName("임대가 끝나도 다른 쪽이 맡기 전에는 번호가 그대로다")
    void expiredLeaseKeepsSeqUntilReclaimed() {
        OrderSaga saga = startedSaga();

        assertThat(saga.isClaimed(NOW.plusSeconds(30))).isFalse();
        assertThat(saga.holdsClaim(1)).isTrue();
    }

    @Test
    @DisplayName("끝난 사가는 맡을 수 없다")
    void cannotClaimFinishedSaga() {
        OrderSaga saga = startedSaga();
        saga.complete(NOW.plusSeconds(3));

        assertThat(saga.isClaimed(NOW.plusSeconds(3))).isFalse();
        assertThat(saga.claim(NOW.plusSeconds(3), NOW.plusSeconds(33))).isFalse();
        assertThat(saga.getClaimSeq()).isEqualTo(1);
    }

    @Test
    @DisplayName("보상을 시작하면 임대를 비우고 바로 확인 대상이 된다")
    void startCompensationReleasesLease() {
        OrderSaga saga = startedSaga();

        saga.startCompensation("주문 확정 실패", NOW.plusSeconds(20));

        assertThat(saga.isCompensating()).isTrue();
        assertThat(saga.getClaimedUntil()).isNull();
        assertThat(saga.getNextCheckAt()).isEqualTo(NOW.plusSeconds(20));
        assertThat(saga.getClaimSeq()).isEqualTo(1);
    }

    @Test
    @DisplayName("완료하면 더 이상 확인 대상이 아니다")
    void complete() {
        OrderSaga saga = startedSaga();

        saga.complete(NOW.plusSeconds(3));

        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(saga.getNextCheckAt()).isNull();
        assertThat(saga.getFinishedAt()).isEqualTo(NOW.plusSeconds(3));
    }

    @Test
    @DisplayName("환불 사가는 아무도 맡지 않은 채, 바로 확인 대상으로 시작한다")
    void startRefund() {
        OrderSaga saga = OrderSaga.startRefund(1L, "pay-key-1", NOW);

        assertThat(saga.getType()).isEqualTo(SagaType.REFUND);
        assertThat(saga.isRefund()).isTrue();
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(saga.getNextCheckAt()).isEqualTo(NOW);
        assertThat(saga.getClaimedUntil()).isNull();
        assertThat(saga.getClaimSeq()).isEqualTo(0);
        assertThat(saga.getAttemptCount()).isEqualTo(0);
    }

    private OrderSaga sagaIn(SagaType type, SagaStatus status) {
        OrderSaga saga = type == SagaType.REFUND ? OrderSaga.startRefund(1L, "pay-key-1", NOW) : startedSaga();
        switch (status) {
            case STARTED -> {
            }
            case COMPLETED -> saga.complete(NOW);
            case COMPENSATING -> saga.startCompensation("주문 확정 실패", NOW);
            case COMPENSATED -> saga.compensated(NOW);
            case COMPENSATION_FAILED -> {
                saga.startCompensation("주문 확정 실패", NOW);
                saga.giveUp("PG 점검 중", NOW);
            }
            case FAILED -> saga.giveUp("PG 점검 중", NOW);
        }
        return saga;
    }

    @ParameterizedTest(name = "{0} 사가가 {1}이면 {2}")
    @CsvSource({
            "PAYMENT, STARTED, INQUIRE_PAYMENT",
            "PAYMENT, COMPENSATING, CANCEL_PAYMENT",
            "PAYMENT, COMPLETED, NONE",
            "PAYMENT, COMPENSATED, NONE",
            "PAYMENT, COMPENSATION_FAILED, NONE",
            "REFUND, STARTED, CANCEL_PAYMENT",
            "REFUND, COMPLETED, NONE",
            "REFUND, FAILED, NONE"
    })
    @DisplayName("사가의 다음 단계는 종류와 상태의 조합으로 정해진다")
    void nextStepByTypeAndStatus(SagaType type, SagaStatus status, SagaStep expected) {
        OrderSaga saga = sagaIn(type, status);

        assertThat(saga.getType()).isEqualTo(type);
        assertThat(saga.getStatus()).isEqualTo(status);
        assertThat(saga.nextStep()).isEqualTo(expected);
    }

    @Test
    @DisplayName("환불 사가는 보상을 시작할 수도 보상으로 끝낼 수도 없다")
    void refundSagaCannotCompensate() {
        OrderSaga refund = OrderSaga.startRefund(1L, "pay-key-1", NOW);

        assertErrorCode(() -> refund.startCompensation("주문 확정 실패", NOW), ErrorCode.INVALID_SAGA_STATE);
        assertErrorCode(() -> refund.compensated(NOW), ErrorCode.INVALID_SAGA_STATE);
        assertThat(refund.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(refund.nextStep()).isEqualTo(SagaStep.CANCEL_PAYMENT);
    }

    @Test
    @DisplayName("결제 취소를 포기하면 환불 사가는 실패로, 결제 사가는 보상 실패로 끝난다")
    void giveUp() {
        OrderSaga refund = OrderSaga.startRefund(1L, "pay-key-1", NOW);
        OrderSaga compensating = startedSaga();
        compensating.startCompensation("주문 확정 실패", NOW);

        refund.giveUp("PG 점검 중", NOW.plusMinutes(3));
        compensating.giveUp("PG 점검 중", NOW.plusMinutes(3));

        assertThat(refund.getStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(refund.getNextCheckAt()).isNull();
        assertThat(refund.getLastError()).isEqualTo("PG 점검 중");
        assertThat(compensating.getStatus()).isEqualTo(SagaStatus.COMPENSATION_FAILED);
    }

    @Test
    @DisplayName("결제 결과를 기다리는 결제 사가는 결제 취소를 포기할 수 없다")
    void cannotGiveUpWhileAwaitingPaymentResult() {
        OrderSaga started = startedSaga();

        assertErrorCode(() -> started.giveUp("PG 점검 중", NOW), ErrorCode.INVALID_SAGA_STATE);
    }

    @Test
    @DisplayName("이미 끝난 사가는 다시 끝낼 수 없다")
    void cannotFinishTwice() {
        OrderSaga saga = startedSaga();
        saga.complete(NOW);

        assertErrorCode(() -> saga.compensated(NOW), ErrorCode.INVALID_SAGA_STATE);
        assertErrorCode(() -> saga.complete(NOW), ErrorCode.INVALID_SAGA_STATE);
    }

    @Test
    @DisplayName("미루면 시도 횟수가 오르고 다음 확인 시각이 바뀌며 선점을 놓는다")
    void postpone() {
        OrderSaga saga = startedSaga();

        saga.postpone("read timeout", NOW.plusMinutes(5));

        assertThat(saga.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(saga.getAttemptCount()).isEqualTo(1);
        assertThat(saga.getLastError()).isEqualTo("read timeout");
        assertThat(saga.getNextCheckAt()).isEqualTo(NOW.plusMinutes(5));
        assertThat(saga.isClaimed(NOW)).isFalse();
    }

}