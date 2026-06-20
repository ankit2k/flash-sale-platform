package com.flashsale.order.kafka.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.order.enums.PaymentStatus;
import com.flashsale.order.kafka.event.PaymentResultEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentResultConsumer {

    private final PaymentResultApplier paymentResultApplier;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.topics.payment-success}", groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentSuccess(ConsumerRecord<String, String> record, Acknowledgment ack) {
        handle(record, PaymentStatus.SUCCESS);
        ack.acknowledge();
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-failed}", groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentFailed(ConsumerRecord<String, String> record, Acknowledgment ack) {
        handle(record, PaymentStatus.FAILED);
        ack.acknowledge();
    }

    private void handle(ConsumerRecord<String, String> record, PaymentStatus resultStatus) {
        PaymentResultEvent event = deserialize(record.value());
        log.info("Received {} event {} for order {} / payment {}", resultStatus, event.eventId(), event.orderId(), event.paymentId());
        paymentResultApplier.applyResult(event, resultStatus);
    }

    private PaymentResultEvent deserialize(String json) {
        try {
            return objectMapper.readValue(json, PaymentResultEvent.class);
        } catch (Exception e) {
            // Throwing here lets Spring Kafka's retry + DLQ machinery handle malformed payloads (Scenario 3).
            throw new IllegalStateException("Failed to deserialize PaymentResultEvent: " + json, e);
        }
    }
}
