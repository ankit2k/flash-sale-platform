package com.flashsale.order.kafka.event;

import com.flashsale.order.enums.ForceStatus;
import com.flashsale.order.enums.PaymentMethod;

import java.time.LocalDateTime;

/** Published by order-service (via the outbox) when a payment is initiated; consumed by payment-processor-service. */
public record PaymentRequestedEvent(
        String eventId,
        String orderId,
        String paymentId,
        Long userId,
        Long productId,
        Long amount,
        PaymentMethod paymentMethod,
        ForceStatus forceStatus,
        LocalDateTime requestedAt
) {
}
