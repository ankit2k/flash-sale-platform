package com.flashsale.order.service;

import com.flashsale.order.dto.request.OrderRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.OrderResponse;
import com.flashsale.order.entity.Order;
import com.flashsale.order.entity.Product;
import com.flashsale.order.enums.IdempotencyRequestType;
import com.flashsale.order.exception.DuplicatePurchaseException;
import com.flashsale.order.exception.InsufficientInventoryException;
import com.flashsale.order.exception.InvalidSaleWindowException;
import com.flashsale.order.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ProductService productService;
    @Mock
    private InventoryService inventoryService;
    @Mock
    private IdempotencyService idempotencyService;

    private OrderService orderService;

    private Product activeProduct;
    private OrderRequest request;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, productService, inventoryService, idempotencyService);

        LocalDateTime now = LocalDateTime.now();
        activeProduct = Product.builder()
                .id(1L)
                .name("iPhone 17")
                .price(100_000L)
                .stock(10)
                .saleStartTime(now.minusMinutes(5))
                .saleEndTime(now.plusMinutes(5))
                .build();

        request = OrderRequest.builder()
                .userId(101L)
                .productId(1L)
                .quantity(2)
                .build();

        when(idempotencyService.claim(eq("key-1"), eq(IdempotencyRequestType.ORDER_CREATE), any()))
                .thenReturn(IdempotencyClaim.fresh(99L));
    }

    @Test
    void createOrder_success_reservesInventoryAndPersistsPendingOrder() {
        when(productService.findProductOrThrow(1L)).thenReturn(activeProduct);
        when(inventoryService.reserve(eq(1L), eq(101L), eq(2), anyString()))
                .thenReturn(InventoryService.ReservationResult.SUCCESS);
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        ApiResult<OrderResponse> result = orderService.createOrder(request, "key-1");

        assertThat(result.status()).isEqualTo(201);
        assertThat(result.body().getUserId()).isEqualTo(101L);
        assertThat(result.body().getProductId()).isEqualTo(1L);
        assertThat(result.body().getQuantity()).isEqualTo(2);
        assertThat(result.body().getAmount()).isEqualTo(200_000L);

        verify(idempotencyService).complete(eq(99L), eq(201), any());
        verify(idempotencyService, never()).releaseOnFailure(any());
    }

    @Test
    void createOrder_outsideSaleWindow_throwsAndReleasesClaim() {
        Product inactiveProduct = Product.builder()
                .id(1L).name("x").price(100L).stock(10)
                .saleStartTime(LocalDateTime.now().plusHours(1))
                .saleEndTime(LocalDateTime.now().plusHours(2))
                .build();
        when(productService.findProductOrThrow(1L)).thenReturn(inactiveProduct);

        assertThatThrownBy(() -> orderService.createOrder(request, "key-1"))
                .isInstanceOf(InvalidSaleWindowException.class);

        verify(inventoryService, never()).reserve(any(), any(), anyInt(), any());
        verify(idempotencyService).releaseOnFailure(99L);
    }

    @Test
    void createOrder_insufficientStock_throwsInsufficientInventoryException() {
        when(productService.findProductOrThrow(1L)).thenReturn(activeProduct);
        when(inventoryService.reserve(eq(1L), eq(101L), eq(2), anyString()))
                .thenReturn(InventoryService.ReservationResult.INSUFFICIENT_STOCK);

        assertThatThrownBy(() -> orderService.createOrder(request, "key-1"))
                .isInstanceOf(InsufficientInventoryException.class);

        verify(orderRepository, never()).save(any());
        verify(idempotencyService).releaseOnFailure(99L);
    }

    @Test
    void createOrder_alreadyPurchasedByUser_throwsDuplicatePurchaseException() {
        when(productService.findProductOrThrow(1L)).thenReturn(activeProduct);
        when(inventoryService.reserve(eq(1L), eq(101L), eq(2), anyString()))
                .thenReturn(InventoryService.ReservationResult.ALREADY_PURCHASED);

        assertThatThrownBy(() -> orderService.createOrder(request, "key-1"))
                .isInstanceOf(DuplicatePurchaseException.class);

        verify(orderRepository, never()).save(any());
        verify(idempotencyService).releaseOnFailure(99L);
    }

    @Test
    void createOrder_persistFailsAfterReservation_compensatesByReleasingInventory() {
        when(productService.findProductOrThrow(1L)).thenReturn(activeProduct);
        when(inventoryService.reserve(eq(1L), eq(101L), eq(2), anyString()))
                .thenReturn(InventoryService.ReservationResult.SUCCESS);
        when(orderRepository.save(any(Order.class))).thenThrow(new RuntimeException("DB unavailable"));

        assertThatThrownBy(() -> orderService.createOrder(request, "key-1"))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("DB unavailable");

        // The whole point of the test: a failed persist after a successful Redis
        // reservation must give the stock back, or it is lost forever.
        verify(inventoryService).release(1L, 101L, 2);
        verify(idempotencyService).releaseOnFailure(99L);
    }
}
