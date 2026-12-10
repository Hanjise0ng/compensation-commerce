package com.han.commerce.support;

import com.han.commerce.stock.domain.Stock;
import com.han.commerce.stock.domain.StockRepository;
import com.han.commerce.stock.infrastructure.persistence.StockJpaRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@Primary
public class FaultyStockRepository implements StockRepository {

    private final StockJpaRepository delegate;
    private final AtomicBoolean failNext = new AtomicBoolean();

    public FaultyStockRepository(StockJpaRepository delegate) {
        this.delegate = delegate;
    }

    public void failNextLock() {
        failNext.set(true);
    }

    public void reset() {
        failNext.set(false);
    }

    @Override
    public List<Stock> findAllByProductIdsForUpdate(Collection<Long> productIds) {
        if (failNext.compareAndSet(true, false)) {
            throw new IllegalStateException("DB 연결이 끊어졌습니다 (테스트용 오류)");
        }
        return delegate.findAllByProductIdsForUpdate(productIds);
    }

}