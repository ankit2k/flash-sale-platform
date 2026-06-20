package com.flashsale.paymentprocessor.event;

import java.time.LocalDateTime;

/**
 * Mirrors order-service's event of the same name. Deliberately duplicated rather
 * than shared via a common library: these two services are independently
 * deployable, and a shared-jar dependency would re-couple them at compile time,
 * defeating the point of splitting them. The Kafka topic + JSON schema is the
 * actual contract between them; this is consumer-driven contract style decoupling.
 */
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
