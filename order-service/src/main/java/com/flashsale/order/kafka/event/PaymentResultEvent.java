package com.flashsale.order.kafka.event;

import com.flashsale.order.enums.PaymentStatus;

import java.time.LocalDateTime;

/** Published by payment-processor-service to "payment.success" / "payment.failed"; consumed by order-service. */
public record PaymentResultEvent(
        String eventId,
        String orderId,
        String paymentId,
        PaymentStatus status,
        String gatewayReference,
        String reason,
        LocalDateTime processedAt
) {
}
