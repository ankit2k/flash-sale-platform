package com.flashsale.order.scheduler;

import com.flashsale.order.entity.Order;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.lock.DistributedLockService;
import com.flashsale.order.repository.OrderRepository;
import com.flashsale.order.service.OrderExpiryTransaction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Implements section 4.5 (Inventory Reservation Expiry) and Scenario 2 (Payment
 * timeout). Runs under a distributed lock so that, with multiple order-service
 * instances, only one sweeps the table per tick - duplicate sweeps would otherwise
 * be harmless (the CAS update in {@code expireOne} is idempotent) but wasteful.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderExpiryScheduler {

    private static final String LOCK_KEY = "lock:order-expiry-sweep";
    private static final List<OrderStatus> EXPIRABLE = List.of(OrderStatus.PENDING, OrderStatus.PAYMENT_PENDING);

    private final OrderRepository orderRepository;
    private final OrderExpiryTransaction orderExpiryTransaction;
    private final DistributedLockService lockService;

    @Scheduled(fixedDelayString = "${app.order.expiry-sweep-interval-ms:15000}")
    public void expireStaleReservations() {
        DistributedLockService.LockHandle lock = lockService.tryLock(LOCK_KEY, Duration.ofSeconds(30));
        if (!lock.acquired()) {
            return;
        }
        try {
            List<Order> expired = orderRepository.findExpired(EXPIRABLE, LocalDateTime.now());
            if (!expired.isEmpty()) {
                log.info("Expiry sweep found {} stale reservation(s)", expired.size());
            }
            for (Order order : expired) {
                orderExpiryTransaction.expireOne(order);
            }
        } finally {
            lockService.unlock(lock);
        }
    }
}
