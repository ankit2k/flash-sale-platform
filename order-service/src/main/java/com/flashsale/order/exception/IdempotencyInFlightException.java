package com.flashsale.order.exception;

/** Thrown when a request with the same Idempotency-Key is still being processed by a concurrent caller. */
public class IdempotencyInFlightException extends RuntimeException {
    public IdempotencyInFlightException(String message) {
        super(message);
    }
}
