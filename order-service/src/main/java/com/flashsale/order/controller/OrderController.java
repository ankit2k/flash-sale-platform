package com.flashsale.order.controller;

import com.flashsale.order.dto.request.OrderRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.OrderResponse;
import com.flashsale.order.exception.RateLimitExceededException;
import com.flashsale.order.ratelimit.RedisRateLimiter;
import com.flashsale.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Order placement under inventory contention")
public class OrderController {

    private final OrderService orderService;
    private final RedisRateLimiter rateLimiter;

    @PostMapping
    @Operation(summary = "Create an order", description = "Reserves inventory atomically and creates a PENDING order. " +
            "Requires an Idempotency-Key header; replays with the same key return the original response unchanged.")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody OrderRequest request,
            @Parameter(description = "Client-generated unique key, reused for retries of the same logical request")
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header must not be blank");
        }

        if (!rateLimiter.isAllowed(String.valueOf(request.getUserId()))) {
            throw new RateLimitExceededException("Too many order attempts for user " + request.getUserId() + ". Please slow down.");
        }

        ApiResult<OrderResponse> result = orderService.createOrder(request, idempotencyKey);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get order details")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable String orderId) {
        return ResponseEntity.ok(orderService.getOrder(orderId));
    }
}
