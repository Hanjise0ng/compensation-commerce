package com.han.commerce.order.infrastructure.persistence;

import com.han.commerce.order.domain.saga.OrderSaga;
import com.han.commerce.order.domain.saga.OrderSagaRepository;
import com.han.commerce.order.domain.saga.SagaType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderSagaJpaRepository extends OrderSagaRepository, JpaRepository<OrderSaga, Long> {

    @Override
    Optional<OrderSaga> findById(Long id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from OrderSaga s where s.id = :id")
    Optional<OrderSaga> findByIdForUpdate(@Param("id") Long id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from OrderSaga s where s.type = :type and s.orderId = :orderId")
    Optional<OrderSaga> findByTypeAndOrderIdForUpdate(@Param("type") SagaType type, @Param("orderId") Long orderId);

    @Override
    @Query(value = """
            SELECT id
            FROM order_saga
            WHERE next_check_at <= :now
              AND (claimed_until IS NULL OR claimed_until <= :now)
            ORDER BY next_check_at
            LIMIT :limit
            """, nativeQuery = true)
    List<Long> findDueIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

}