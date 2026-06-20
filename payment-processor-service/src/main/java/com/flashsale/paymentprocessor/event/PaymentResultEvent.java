package com.flashsale.paymentprocessor.event;

import java.time.LocalDateTime;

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
