package com.flashsale.order.controller;

import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Asynchronous, idempotent payment initiation")
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    @Operation(summary = "Initiate payment", description = "Validates the order, transitions it to PAYMENT_PENDING, and " +
            "publishes payment.requested for asynchronous processing. Returns 202 Accepted - poll GET /{paymentId} for the outcome. " +
            "Requires an Idempotency-Key header.")
    public ResponseEntity<PaymentResponse> initiatePayment(
            @Valid @RequestBody PaymentRequest request,
            @Parameter(description = "Client-generated unique key, reused for retries of the same logical request")
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header must not be blank");
        }

        ApiResult<PaymentResponse> result = paymentService.initiatePayment(request, idempotencyKey);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get payment details")
    public ResponseEntity<PaymentResponse> getPayment(@PathVariable String paymentId) {
        return ResponseEntity.ok(paymentService.getPayment(paymentId));
    }
}
