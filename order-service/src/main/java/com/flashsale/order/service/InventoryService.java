package com.flashsale.order.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * All inventory contention is resolved here, in Redis, using single-threaded Lua
 * scripts. This is what lets thousands of concurrent requests for the same product
 * be serialized cheaply without taking a database row lock per attempt: Redis
 * executes each script atomically, so "check stock" and "decrement stock" can never
 * interleave between two callers.
 *
 * The MySQL {@code products.stock} column remains the durable source of truth
 * used to seed/reset this cache; Redis is the real-time, contended counter used
 * only while a sale is active.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryService {

    private static final String STOCK_KEY_PREFIX = "inventory:stock:";
    private static final String PURCHASED_KEY_PREFIX = "inventory:purchased:";

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> reserveInventoryScript;
    private final DefaultRedisScript<Long> releaseInventoryScript;

    public enum ReservationResult {
        SUCCESS, ALREADY_PURCHASED, INSUFFICIENT_STOCK, NOT_INITIALIZED
    }

    public void initializeStock(Long productId, int stock) {
        redisTemplate.opsForValue().set(stockKey(productId), String.valueOf(stock));
    }

    public int getAvailableStock(Long productId) {
        String value = redisTemplate.opsForValue().get(stockKey(productId));
        return value == null ? 0 : Integer.parseInt(value);
    }

    /**
     * Attempts to atomically reserve {@code quantity} units for {@code userId} on
     * {@code productId}, while also enforcing the "one purchase per user per
     * product" rule via a dedicated flag key. See {@code reserveInventoryScript} in
     * {@link com.flashsale.order.config.RedisConfig} for the exact semantics.
     */
    public ReservationResult reserve(Long productId, Long userId, int quantity, String orderId) {
        List<String> keys = List.of(stockKey(productId), purchasedKey(productId, userId));
        Long result = redisTemplate.execute(reserveInventoryScript, keys, String.valueOf(quantity), orderId);
        if (result == null) {
            return ReservationResult.NOT_INITIALIZED;
        }
        if (result == -3) {
            return ReservationResult.NOT_INITIALIZED;
        }
        if (result == -2) {
            return ReservationResult.ALREADY_PURCHASED;
        }
        if (result == -1) {
            return ReservationResult.INSUFFICIENT_STOCK;
        }
        log.debug("Reserved {} unit(s) of product {} for user {} (order {}). Remaining stock: {}",
                quantity, productId, userId, orderId, result);
        return ReservationResult.SUCCESS;
    }

    /** Restores stock and clears the purchase flag - called on payment failure, expiry, or compensation. */
    public void release(Long productId, Long userId, int quantity) {
        List<String> keys = List.of(stockKey(productId), purchasedKey(productId, userId));
        Long remaining = redisTemplate.execute(releaseInventoryScript, keys, String.valueOf(quantity));
        log.debug("Released {} unit(s) of product {} reserved by user {}. Remaining stock: {}",
                quantity, productId, userId, remaining);
    }

    private String stockKey(Long productId) {
        return STOCK_KEY_PREFIX + productId;
    }

    private String purchasedKey(Long productId, Long userId) {
        return PURCHASED_KEY_PREFIX + productId + ":" + userId;
    }
}
