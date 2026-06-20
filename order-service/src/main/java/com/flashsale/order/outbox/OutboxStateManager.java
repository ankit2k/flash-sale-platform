package com.flashsale.order.outbox;

import com.flashsale.order.enums.OutboxStatus;
import com.flashsale.order.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Holds transactional updates for outbox rows. This lives in its own bean so
 * callers go through Spring's proxy; self-invoking {@code @Transactional}
 * methods from {@link OutboxPublisher} would skip transaction creation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxStateManager {

    private static final int MAX_RETRIES = 5;

    private final OutboxEventRepository outboxEventRepository;

    @Transactional
    public void markPublished(Long id) {
        outboxEventRepository.findById(id).ifPresent(e -> {
            e.setStatus(OutboxStatus.PUBLISHED);
            e.setPublishedAt(LocalDateTime.now());
        });
    }

    @Transactional
    public void markFailedAttempt(Long id) {
        outboxEventRepository.findById(id).ifPresent(e -> {
            int retries = e.getRetryCount() + 1;
            e.setRetryCount(retries);
            if (retries >= MAX_RETRIES) {
                e.setStatus(OutboxStatus.FAILED);
                log.error("Outbox event {} exceeded max retries ({}) and is now FAILED - needs manual reprocessing", id, MAX_RETRIES);
            }
        });
    }
}
