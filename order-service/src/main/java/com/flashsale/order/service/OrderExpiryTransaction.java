package com.flashsale.order.service;

import com.flashsale.order.entity.Order;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Holds the transactional boundary for expiring a stale reservation. This is a
 * separate bean so the scheduler calls through Spring's proxy; self-invoking an
 * {@code @Transactional} method from the same class would silently skip the
 * transaction and break the modifying JPA query.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderExpiryTransaction {

    private final OrderRepository orderRepository;
    private final InventoryService inventoryService;

    @Transactional
    public void expireOne(Order order) {
        int updated = orderRepository.updateStatusIfCurrent(order.getId(), order.getStatus(), OrderStatus.EXPIRED, null);
        if (updated > 0) {
            inventoryService.release(order.getProductId(), order.getUserId(), order.getQuantity());
            log.info("Order {} EXPIRED (reservation timed out at {}); inventory released", order.getId(), order.getReservationExpiresAt());
        } else {
            log.debug("Order {} state changed before expiry could apply; skipping", order.getId());
        }
    }
}
