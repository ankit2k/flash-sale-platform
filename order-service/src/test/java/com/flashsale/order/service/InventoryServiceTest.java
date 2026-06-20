package com.flashsale.order.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private DefaultRedisScript<Long> reserveInventoryScript;
    @Mock
    private DefaultRedisScript<Long> releaseInventoryScript;

    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        inventoryService = new InventoryService(redisTemplate, reserveInventoryScript, releaseInventoryScript);
    }

    @Test
    void reserve_scriptReturnsRemainingStock_mapsToSuccess() {
        when(redisTemplate.execute(eq(reserveInventoryScript), any(List.class), eq("2"), eq("ORD-1")))
                .thenReturn(8L);

        InventoryService.ReservationResult result = inventoryService.reserve(1L, 101L, 2, "ORD-1");

        assertThat(result).isEqualTo(InventoryService.ReservationResult.SUCCESS);
    }

    @Test
    void reserve_scriptReturnsMinusOne_mapsToInsufficientStock() {
        when(redisTemplate.execute(eq(reserveInventoryScript), any(List.class), eq("2"), eq("ORD-1")))
                .thenReturn(-1L);

        assertThat(inventoryService.reserve(1L, 101L, 2, "ORD-1"))
                .isEqualTo(InventoryService.ReservationResult.INSUFFICIENT_STOCK);
    }

    @Test
    void reserve_scriptReturnsMinusTwo_mapsToAlreadyPurchased() {
        when(redisTemplate.execute(eq(reserveInventoryScript), any(List.class), eq("2"), eq("ORD-1")))
                .thenReturn(-2L);

        assertThat(inventoryService.reserve(1L, 101L, 2, "ORD-1"))
                .isEqualTo(InventoryService.ReservationResult.ALREADY_PURCHASED);
    }

    @Test
    void reserve_scriptReturnsMinusThree_mapsToNotInitialized() {
        when(redisTemplate.execute(eq(reserveInventoryScript), any(List.class), eq("2"), eq("ORD-1")))
                .thenReturn(-3L);

        assertThat(inventoryService.reserve(1L, 101L, 2, "ORD-1"))
                .isEqualTo(InventoryService.ReservationResult.NOT_INITIALIZED);
    }

    @Test
    void getAvailableStock_parsesStoredValue() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("inventory:stock:1")).thenReturn("7");

        assertThat(inventoryService.getAvailableStock(1L)).isEqualTo(7);
    }

    @Test
    void getAvailableStock_keyMissing_returnsZero() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("inventory:stock:1")).thenReturn(null);

        assertThat(inventoryService.getAvailableStock(1L)).isEqualTo(0);
    }

    @Test
    void release_invokesReleaseScriptWithCorrectKeysAndArgs() {
        when(redisTemplate.execute(eq(releaseInventoryScript), any(List.class), eq("2")))
                .thenReturn(10L);

        inventoryService.release(1L, 101L, 2);

        verify(redisTemplate).execute(eq(releaseInventoryScript), any(List.class), eq("2"));
    }
}
