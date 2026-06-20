package com.flashsale.order.outbox;

import com.flashsale.order.entity.OutboxEvent;
import com.flashsale.order.enums.OutboxStatus;
import com.flashsale.order.lock.DistributedLockService;
import com.flashsale.order.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Publishes {@link OutboxEvent} rows written by {@code PaymentInitiationTransaction}
 * to Kafka. Runs under a short-lived distributed lock so that, if order-service is
 * scaled out to multiple instances, only one of them drains the table at a time -
 * harmless if skipped (Kafka's idempotent producer + the consumer's own idempotency
 * checks tolerate occasional duplicate publishes), but avoids wasted work.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private static final String LOCK_KEY = "lock:outbox-publisher";

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final DistributedLockService lockService;
    private final OutboxStateManager outboxStateManager;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:500}")
    public void publishPending() {
        DistributedLockService.LockHandle lock = lockService.tryLock(LOCK_KEY, Duration.ofSeconds(10));
        if (!lock.acquired()) {
            return;
        }
        try {
            List<OutboxEvent> batch = outboxEventRepository.findTop100ByStatusOrderByIdAsc(OutboxStatus.PENDING);
            for (OutboxEvent event : batch) {
                publishOne(event);
            }
        } finally {
            lockService.unlock(lock);
        }
    }

    private void publishOne(OutboxEvent event) {
        try {
            kafkaTemplate.send(event.getTopic(), event.getEventKey(), event.getPayload())
                    .get(5, TimeUnit.SECONDS);
            outboxStateManager.markPublished(event.getId());
            log.debug("Published outbox event {} to topic {}", event.getId(), event.getTopic());
        } catch (Exception e) {
            log.warn("Failed to publish outbox event {} (attempt {}): {}", event.getId(), event.getRetryCount() + 1, e.getMessage());
            outboxStateManager.markFailedAttempt(event.getId());
        }
    }
}
