package com.flashsale.order.concurrency;

import com.flashsale.order.config.RedisConfig;
import com.flashsale.order.service.InventoryService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Validates the central concurrency guarantee from the spec: with stock = 10 and
 * 50 simultaneous buyers for the same product, exactly 10 reservations succeed,
 * stock never goes negative, and no user is double-counted. This exercises the
 * real Redis Lua script (not a mock), because the atomicity guarantee lives
 * entirely in that script's single-threaded execution.
 */
@Testcontainers
class ConcurrentOrderPlacementTest {

    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static LettuceConnectionFactory connectionFactory;
    static InventoryService inventoryService;

    @BeforeAll
    static void setUp() {
        redis.start();

        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(config);
        connectionFactory.afterPropertiesSet();

        RedisTemplate<String, String> redisTemplate = new RedisConfig().redisTemplate(connectionFactory);
        inventoryService = new InventoryService(redisTemplate, new RedisConfig().reserveInventoryScript(), new RedisConfig().releaseInventoryScript());
    }

    @AfterAll
    static void tearDown() {
        connectionFactory.destroy();
        redis.stop();
    }

    @Test
    void fiftyConcurrentBuyers_stockOfTen_exactlyTenSucceedAndStockNeverNegative() throws InterruptedException {
        Long productId = 1L;
        int initialStock = 10;
        int buyerCount = 50;

        inventoryService.initializeStock(productId, initialStock);

        ExecutorService pool = Executors.newFixedThreadPool(buyerCount);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();

        List<Future<?>> futures = IntStream.range(0, buyerCount)
                .mapToObj(i -> pool.submit(() -> {
                    try {
                        startGate.await();
                        long userId = 1000L + i; // distinct user per attempt - tests pure stock contention
                        InventoryService.ReservationResult result =
                                inventoryService.reserve(productId, userId, 1, "ORD-" + i);
                        if (result == InventoryService.ReservationResult.SUCCESS) {
                            successCount.incrementAndGet();
                        } else {
                            failureCount.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }))
                .collect(Collectors.toList());

        startGate.countDown(); // release all 50 threads at once
        for (Future<?> f : futures) {
            try {
                f.get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        pool.shutdown();

        assertThat(successCount.get()).isEqualTo(initialStock);
        assertThat(failureCount.get()).isEqualTo(buyerCount - initialStock);
        assertThat(inventoryService.getAvailableStock(productId)).isEqualTo(0);
    }

    @Test
    void sameUser_concurrentDuplicateAttempts_onlyOneSucceeds() throws InterruptedException {
        Long productId = 2L;
        inventoryService.initializeStock(productId, 5);

        int attempts = 10;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();

        List<Future<?>> futures = IntStream.range(0, attempts)
                .mapToObj(i -> pool.submit(() -> {
                    try {
                        startGate.await();
                        // Same userId on every attempt - "one purchase per user per product".
                        InventoryService.ReservationResult result =
                                inventoryService.reserve(productId, 555L, 1, "ORD-DUP-" + i);
                        if (result == InventoryService.ReservationResult.SUCCESS) {
                            successCount.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }))
                .collect(Collectors.toList());

        startGate.countDown();
        for (Future<?> f : futures) {
            try {
                f.get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        pool.shutdown();

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(inventoryService.getAvailableStock(productId)).isEqualTo(4);
    }
}
