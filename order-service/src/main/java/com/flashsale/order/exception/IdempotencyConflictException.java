package com.flashsale.order.exception;

/** Thrown when the same Idempotency-Key is reused with a different request payload (Scenario 5). */
public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(String message) {
        super(message);
    }
}
