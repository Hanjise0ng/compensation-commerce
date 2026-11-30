package com.han.commerce.common.domain;

import com.han.commerce.common.domain.error.DomainException;
import com.han.commerce.common.domain.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record Money(@Column(name = "amount", nullable = false) long amount) {

    public static final Money ZERO = new Money(0L);

    public Money {
        if (amount < 0) {
            throw new DomainException(ErrorCode.INVALID_MONEY, String.valueOf(amount));
        }
    }

    public static Money of(long amount) {
        return new Money(amount);
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(amount, other.amount));
    }

    public Money minus(Money other) {
        return new Money(Math.subtractExact(amount, other.amount));
    }

    public Money times(int quantity) {
        return new Money(Math.multiplyExact(amount, (long) quantity));
    }

    public boolean isGreaterThan(Money other) {
        return amount > other.amount;
    }

    public boolean isZero() {
        return amount == 0;
    }

    @Override
    public String toString() {
        return amount + "원";
    }

}