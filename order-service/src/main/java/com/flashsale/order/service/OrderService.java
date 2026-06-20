package com.flashsale.order.service;

import com.flashsale.order.dto.request.OrderRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.OrderResponse;
import com.flashsale.order.entity.Order;
import com.flashsale.order.entity.Product;
import com.flashsale.order.enums.IdempotencyRequestType;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.exception.*;
import com.flashsale.order.repository.OrderRepository;
import com.flashsale.order.util.IdGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductService productService;
    private final InventoryService inventoryService;
    private final IdempotencyService idempotencyService;

    @Value("${app.order.reservation-ttl-minutes:2}")
    private long reservationTtlMinutes;

    private static final List<OrderStatus> EXPIRABLE_STATUSES = List.of(OrderStatus.PENDING, OrderStatus.PAYMENT_PENDING);

    public ApiResult<OrderResponse> createOrder(OrderRequest request, String idempotencyKey) {
        IdempotencyClaim claim = idempotencyService.claim(idempotencyKey, IdempotencyRequestType.ORDER_CREATE, request);
        if (!claim.fresh()) {
            return new ApiResult<>(idempotencyService.readCached(claim.cachedBody(), OrderResponse.class), claim.cachedStatus());
        }

        try {
            OrderResponse response = doCreateOrder(request, idempotencyKey);
            idempotencyService.complete(claim.recordId(), 201, response);
            return new ApiResult<>(response, 201);
        } catch (RuntimeException ex) {
            idempotencyService.releaseOnFailure(claim.recordId());
            throw ex;
        }
    }

    private OrderResponse doCreateOrder(OrderRequest request, String idempotencyKey) {
        Product product = productService.findProductOrThrow(request.getProductId());
        LocalDateTime now = LocalDateTime.now();

        if (!product.isSaleActive(now)) {
            throw new InvalidSaleWindowException(
                    "Sale window for product " + product.getId() + " is not active (window: "
                            + product.getSaleStartTime() + " to " + product.getSaleEndTime() + ", now: " + now + ")");
        }

        String orderId = IdGenerator.orderId();
        InventoryService.ReservationResult reservation =
                inventoryService.reserve(product.getId(), request.getUserId(), request.getQuantity(), orderId);

        switch (reservation) {
            case ALREADY_PURCHASED -> throw new DuplicatePurchaseException(
                    "User " + request.getUserId() + " has already purchased product " + product.getId());
            case INSUFFICIENT_STOCK -> throw new InsufficientInventoryException(
                    "Insufficient stock for product " + product.getId() + ": requested " + request.getQuantity());
            case NOT_INITIALIZED -> throw new ResourceNotFoundException(
                    "Inventory has not been initialized for product " + product.getId());
            case SUCCESS -> { /* fall through */ }
        }

        Order order = Order.builder()
                .id(orderId)
                .userId(request.getUserId())
                .productId(product.getId())
                .quantity(request.getQuantity())
                .amount(product.getPrice() * request.getQuantity())
                .status(OrderStatus.PENDING)
                .idempotencyKey(idempotencyKey)
                .reservationExpiresAt(now.plusMinutes(reservationTtlMinutes))
                .build();
        order.markActive();

        try {
            order = orderRepository.save(order);
        } catch (RuntimeException persistFailure) {
            // Compensate: the Redis reservation succeeded but we failed to durably
            // record the order, so give the inventory back rather than lose it forever.
            log.error("Order persistence failed after inventory reservation for product {} user {}; compensating.",
                    product.getId(), request.getUserId(), persistFailure);
            inventoryService.release(product.getId(), request.getUserId(), request.getQuantity());
            throw persistFailure;
        }

        log.info("Order {} created for user {} / product {} x{} (status=PENDING, expires={})",
                order.getId(), order.getUserId(), order.getProductId(), order.getQuantity(), order.getReservationExpiresAt());

        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(String orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public Order findOrderOrThrow(String orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
    }

    public List<OrderStatus> expirableStatuses() {
        return EXPIRABLE_STATUSES;
    }
}
