package com.han.commerce.order.infrastructure.scheduler;

public record BatchSize(int value) {

    public BatchSize {
        if (value < 1) {
            throw new IllegalArgumentException("한 번에 처리할 건수는 1 이상이어야 합니다: " + value);
        }
    }

}