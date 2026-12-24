package com.han.commerce.order.infrastructure.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BatchSizeTest {

    @Test
    @DisplayName("한 번에 처리할 건수는 1 이상이면 만들 수 있다")
    void positive() {
        assertThat(new BatchSize(1).value()).isEqualTo(1);
        assertThat(new BatchSize(20).value()).isEqualTo(20);
    }

    @Test
    @DisplayName("한 번에 처리할 건수가 0이거나 음수면 만들 수 없다")
    void zeroOrNegative() {
        assertThatThrownBy(() -> new BatchSize(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BatchSize(-1)).isInstanceOf(IllegalArgumentException.class);
    }

}