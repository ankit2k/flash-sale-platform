package com.flashsale.order.repository;

import com.flashsale.order.entity.Order;
import com.flashsale.order.enums.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, String> {

    Optional<Order> findByIdempotencyKey(String idempotencyKey);

    /**
     * Conditional state transition: only succeeds if the order is still in
     * {@code expectedStatus}. This is the guard that prevents a race between,
     * say, the expiry scheduler and an in-flight payment.success callback -
     * whichever update runs first "wins" the row, the other is a no-op.
     */
    @Modifying
    @Query("update Order o set o.status = :newStatus, o.activeGuard = :activeGuard " +
           "where o.id = :orderId and o.status = :expectedStatus")
    int updateStatusIfCurrent(@Param("orderId") String orderId,
                               @Param("expectedStatus") OrderStatus expectedStatus,
                               @Param("newStatus") OrderStatus newStatus,
                               @Param("activeGuard") Integer activeGuard);

    @Query("select o from Order o where o.status in :statuses and o.reservationExpiresAt < :now")
    List<Order> findExpired(@Param("statuses") List<OrderStatus> statuses, @Param("now") LocalDateTime now);
}
