package com.example.cloud_cart.repository;

import com.example.cloud_cart.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import java.util.Collection;
import com.example.cloud_cart.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {
    List<Order> findByUserIdOrderByCreatedAtDesc(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Order> findByRazorpayOrderId(String razorpayOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.orderId = :id")
    Optional<Order> lockById(@Param("id") Long id);

    @Query("select o.orderId from Order o where o.status in :statuses and o.paymentExpiresAt <= :now and o.razorpayOrderId is not null order by o.paymentExpiresAt")
    List<Long> findExpiredIds(@Param("statuses") Collection<OrderStatus> statuses,
                              @Param("now") LocalDateTime now, Pageable pageable);
}