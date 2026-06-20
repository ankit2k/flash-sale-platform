package com.flashsale.order.service;

/**
 * Outcome of an idempotency claim attempt.
 * {@code fresh} = true  -> caller owns the key, must run business logic and call complete()/releaseOnFailure().
 * {@code fresh} = false -> a prior, completed call already exists; {@code cachedStatus}/{@code cachedBody} hold its result.
 */
public record IdempotencyClaim(boolean fresh, Long recordId, Integer cachedStatus, String cachedBody) {

    public static IdempotencyClaim fresh(Long recordId) {
        return new IdempotencyClaim(true, recordId, null, null);
    }

    public static IdempotencyClaim cached(Integer status, String body) {
        return new IdempotencyClaim(false, null, status, body);
    }
}
