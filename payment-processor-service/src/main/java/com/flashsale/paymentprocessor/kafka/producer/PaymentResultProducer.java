package com.flashsale.paymentprocessor.kafka.producer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.paymentprocessor.event.PaymentRequestedEvent;
import com.flashsale.paymentprocessor.event.PaymentResultEvent;
import com.flashsale.paymentprocessor.event.PaymentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Publishes the outcome of gateway emulation to "payment.success" or
 * "payment.failed", which order-service consumes to advance the order/payment
 * state machine. No transactional outbox here (unlike order-service) - this
 * service has no other DB writes to make atomic with the publish besides the
 * idempotency-ledger insert that already happened in PaymentSimulationService, so
 * the dual-write risk is narrower; we accept "publish might occasionally fail
 * after the ledger write succeeds" as a documented trade-off, mitigated by Kafka's
 * idempotent producer and the consumer's own idempotent state transitions.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentResultProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.payment-success}")
    private String paymentSuccessTopic;

    @Value("${app.kafka.topics.payment-failed}")
    private String paymentFailedTopic;

    public void publishResult(PaymentRequestedEvent event, PaymentStatus result, String gatewayReference, String reason) {
        PaymentResultEvent resultEvent = new PaymentResultEvent(
                UUID.randomUUID().toString(),
                event.orderId(),
                event.paymentId(),
                result,
                gatewayReference,
                reason,
                LocalDateTime.now());

        String topic = result == PaymentStatus.SUCCESS ? paymentSuccessTopic : paymentFailedTopic;

        try {
            String payload = objectMapper.writeValueAsString(resultEvent);
            kafkaTemplate.send(topic, event.orderId(), payload);
        } catch (Exception e) {
            log.error("Failed to publish payment result for order {} to topic {}", event.orderId(), topic, e);
            throw new IllegalStateException("Failed to publish payment result", e);
        }
    }
}
