package com.flashsale.paymentprocessor.service;

import com.flashsale.paymentprocessor.entity.ProcessedPaymentEvent;
import com.flashsale.paymentprocessor.event.ForceStatus;
import com.flashsale.paymentprocessor.event.PaymentRequestedEvent;
import com.flashsale.paymentprocessor.event.PaymentStatus;
import com.flashsale.paymentprocessor.kafka.producer.PaymentResultProducer;
import com.flashsale.paymentprocessor.repository.ProcessedPaymentEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Emulates a third-party payment gateway.
 *
 * <p>Mode 1 (default): stochastic outcome at {@code app.simulation.success-rate}
 * (80% success / 20% failure per the spec).</p>
 * <p>Mode 2: {@code forceStatus} on the incoming event overrides the random
 * outcome - used for deterministic integration testing.</p>
 *
 * <p>Idempotency: a unique constraint on {@code processed_payment_events.order_id}
 * guarantees a given order is "charged" exactly once even if payment.requested is
 * delivered more than once (Scenario 4) - the second delivery simply replays the
 * first delivery's already-decided outcome instead of re-rolling the dice.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSimulationService {

    private final ProcessedPaymentEventRepository processedRepository;
    private final PaymentResultProducer resultProducer;

    @Value("${app.simulation.success-rate:0.8}")
    private double successRate;

    @Value("${app.simulation.min-delay-ms:200}")
    private long minDelayMs;

    @Value("${app.simulation.max-delay-ms:800}")
    private long maxDelayMs;

    public void process(PaymentRequestedEvent event) {
        Optional<ProcessedPaymentEvent> existing = processedRepository.findByOrderId(event.orderId());
        if (existing.isPresent()) {
            ProcessedPaymentEvent prior = existing.get();
            log.info("Duplicate payment.requested for order {}; replaying previously-decided outcome {}", event.orderId(), prior.getResult());
            resultProducer.publishResult(event, prior.getResult(), prior.getGatewayReference(), null);
            return;
        }

        simulateGatewayLatency();

        PaymentStatus outcome = decideOutcome(event.forceStatus());
        String gatewayReference = generateGatewayReference();
        String reason = outcome == PaymentStatus.FAILED ? pickFailureReason() : null;

        try {
            processedRepository.save(ProcessedPaymentEvent.builder()
                    .orderId(event.orderId())
                    .paymentId(event.paymentId())
                    .result(outcome)
                    .gatewayReference(gatewayReference)
                    .build());
        } catch (DataIntegrityViolationException raceLost) {
            // Another thread/instance processed the same duplicate event first; defer to their result.
            ProcessedPaymentEvent winner = processedRepository.findByOrderId(event.orderId()).orElseThrow(() -> raceLost);
            resultProducer.publishResult(event, winner.getResult(), winner.getGatewayReference(), null);
            return;
        }

        resultProducer.publishResult(event, outcome, gatewayReference, reason);
        log.info("Processed payment for order {} / payment {}: {} (ref={})",
                event.orderId(), event.paymentId(), outcome, gatewayReference);
    }

    private PaymentStatus decideOutcome(ForceStatus forceStatus) {
        if (forceStatus != null) {
            log.debug("Using forced outcome {} for order (Mode 2 - testing override)", forceStatus);
            return forceStatus == ForceStatus.SUCCESS ? PaymentStatus.SUCCESS : PaymentStatus.FAILED;
        }
        return ThreadLocalRandom.current().nextDouble() < successRate ? PaymentStatus.SUCCESS : PaymentStatus.FAILED;
    }

    private void simulateGatewayLatency() {
        try {
            long delay = ThreadLocalRandom.current().nextLong(minDelayMs, maxDelayMs + 1);
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String generateGatewayReference() {
        return "GW-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    }

    private String pickFailureReason() {
        String[] reasons = {"INSUFFICIENT_FUNDS", "BANK_DECLINED", "GATEWAY_TIMEOUT", "CARD_EXPIRED"};
        return reasons[ThreadLocalRandom.current().nextInt(reasons.length)];
    }
}
