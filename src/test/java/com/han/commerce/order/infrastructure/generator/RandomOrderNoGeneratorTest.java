package com.han.commerce.order.infrastructure.generator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RandomOrderNoGeneratorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 11, 12, 0);

    private final RandomOrderNoGenerator generator = new RandomOrderNoGenerator(() -> NOW);

    @Test
    @DisplayName("주문번호는 접두어, 주문 날짜, 16진수 20자리로 이루어진다")
    void format() {
        String orderNo = generator.generate();

        assertThat(orderNo.matches("ORD-20261111-[0-9A-F]{20}")).isTrue();
    }

    @Test
    @DisplayName("만 번을 만들어도 같은 번호가 나오지 않는다")
    void doesNotRepeat() {
        Set<String> orderNos = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            orderNos.add(generator.generate());
        }

        assertThat(orderNos.size()).isEqualTo(10_000);
    }

}