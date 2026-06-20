package com.flashsale.order.util;

import java.security.SecureRandom;
import java.util.UUID;

public final class IdGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private IdGenerator() {
    }

    public static String orderId() {
        return "ORD-" + shortId();
    }

    public static String paymentId() {
        return "PAY-" + shortId();
    }

    public static String eventId() {
        return UUID.randomUUID().toString();
    }

    /** 12-character base36 id derived from a UUID - compact, collision-resistant enough for this scale. */
    private static String shortId() {
        long high = RANDOM.nextLong();
        return Long.toUnsignedString(high, 36).toUpperCase();
    }
}
