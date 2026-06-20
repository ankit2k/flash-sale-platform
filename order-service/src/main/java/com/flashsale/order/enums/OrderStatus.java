package com.flashsale.order.enums;

/**
 * Order lifecycle states as defined in the specification.
 *
 * Valid transitions:
 *   PENDING -> PAYMENT_PENDING -> PAYMENT_SUCCESS -> CONFIRMED
 *   PENDING -> PAYMENT_PENDING -> PAYMENT_FAILED -> FAILED
 *   PENDING -> EXPIRED                (reservation timeout before payment initiated)
 *   PAYMENT_PENDING -> EXPIRED        (reservation timeout while payment in flight)
 *   CONFIRMED -> REFUNDED             (manual / compensating refund)
 */
public enum OrderStatus {
    PENDING,
    PAYMENT_PENDING,
    PAYMENT_SUCCESS,
    PAYMENT_FAILED,
    CONFIRMED,
    FAILED,
    EXPIRED,
    REFUNDED
}
