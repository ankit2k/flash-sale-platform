package com.flashsale.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.order.entity.IdempotencyRecord;
import com.flashsale.order.enums.IdempotencyRequestType;
import com.flashsale.order.enums.IdempotencyStatus;
import com.flashsale.order.exception.IdempotencyConflictException;
import com.flashsale.order.exception.IdempotencyInFlightException;
import com.flashsale.order.repository.IdempotencyRecordRepository;
import com.flashsale.order.util.HashUtil;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements request-level idempotency for the order-create and payment-initiate
 * endpoints.
 *
 * <p>The claim step runs in its own, immediately-committed transaction
 * (REQUIRES_NEW) so the "claim row exists" fact is visible to every concurrent
 * caller the instant it is written - that's what makes the unique constraint a
 * reliable mutual-exclusion mechanism instead of a best-effort check.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IdempotencyClaim claim(String idempotencyKey, IdempotencyRequestType type, Object requestPayload) {
        String hash = hash(requestPayload);
        try {
            IdempotencyRecord record = IdempotencyRecord.builder()
                    .idempotencyKey(idempotencyKey)
                    .requestType(type)
                    .requestHash(hash)
                    .status(IdempotencyStatus.PROCESSING)
                    .build();
            record = repository.saveAndFlush(record);
            return IdempotencyClaim.fresh(record.getId());
        } catch (DataIntegrityViolationException e) {
            // The failed insert leaves a transient/invalid entity in the current
            // persistence context; clear it before issuing the follow-up lookup or
            // Hibernate may auto-flush and throw an AssertionFailure instead of our
            // intended idempotency error response.
            entityManager.clear();

            IdempotencyRecord existing = repository.findByIdempotencyKeyAndRequestType(idempotencyKey, type)
                    .orElseThrow(() -> e);

            if (!existing.getRequestHash().equals(hash)) {
                // Scenario 5: same key, different payload.
                throw new IdempotencyConflictException(
                        "Idempotency-Key '" + idempotencyKey + "' was already used with a different request payload");
            }
            if (existing.getStatus() == IdempotencyStatus.PROCESSING) {
                throw new IdempotencyInFlightException(
                        "A request with Idempotency-Key '" + idempotencyKey + "' is already being processed. Retry shortly.");
            }
            log.info("Idempotent replay for key {} ({}): returning cached response", idempotencyKey, type);
            return IdempotencyClaim.cached(existing.getResponseStatus(), existing.getResponseBody());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long recordId, int responseStatus, Object responseBody) {
        repository.findById(recordId).ifPresent(record -> {
            record.setStatus(IdempotencyStatus.COMPLETED);
            record.setResponseStatus(responseStatus);
            record.setResponseBody(toJson(responseBody));
        });
    }

    /** Releases a claim whose business logic threw, so a later retry with the same key can re-attempt cleanly. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseOnFailure(Long recordId) {
        repository.deleteById(recordId);
    }

    public <T> T readCached(String body, Class<T> type) {
        try {
            return objectMapper.readValue(body, type);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize cached idempotent response", e);
        }
    }

    private String hash(Object payload) {
        return HashUtil.sha256(toJson(payload));
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize payload for idempotency hashing", e);
        }
    }
}
