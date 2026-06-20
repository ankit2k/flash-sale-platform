package com.flashsale.paymentprocessor.kafka.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.paymentprocessor.event.PaymentRequestedEvent;
import com.flashsale.paymentprocessor.service.PaymentSimulationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentRequestConsumer {

    private final PaymentSimulationService paymentSimulationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.topics.payment-requested}", groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentRequested(ConsumerRecord<String, String> record, Acknowledgment ack) {
        PaymentRequestedEvent event = deserialize(record.value());
        log.info("Received payment.requested for order {} / payment {}", event.orderId(), event.paymentId());

        // Any exception propagates to Spring Kafka's DefaultErrorHandler, which retries
        // a few times then routes to payment.requested.DLT (Scenario 3). We only ack
        // after process() completes without throwing, so a mid-processing crash (service
        // interruption) leaves the offset uncommitted and the record is redelivered on
        // restart - safe because process() is idempotent per orderId.
        paymentSimulationService.process(event);
        ack.acknowledge();
    }

    private PaymentRequestedEvent deserialize(String json) {
        try {
            return objectMapper.readValue(json, PaymentRequestedEvent.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize PaymentRequestedEvent: " + json, e);
        }
    }
}
