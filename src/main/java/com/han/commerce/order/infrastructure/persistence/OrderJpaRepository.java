package com.han.commerce.order.infrastructure.persistence;

import com.han.commerce.order.domain.Order;
import com.han.commerce.order.domain.OrderRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderJpaRepository extends OrderRepository, JpaRepository<Order, Long> {

    @Override
    Optional<Order> findById(Long id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.orderNo = :orderNo")
    Optional<Order> findByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Override
    @Query(value = """
            SELECT id
            FROM orders
            WHERE expires_at <= :now
              AND status = 'PENDING'
            ORDER BY expires_at
            LIMIT :limit
            """, nativeQuery = true)
    List<Long> findExpiredOrderIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

}