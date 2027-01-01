package com.elitecloakroom.api.payment;

/**
 * The state of a Razorpay order and its payment, set only from the signed webhook (part 3.4), never
 * from what the browser says. The database has the same list in {@code payments_status_check}.
 */
public enum PaymentStatus {
    /** The order exists; nothing was paid yet. */
    CREATED,
    AUTHORIZED,
    /** The money was taken. */
    CAPTURED,
    FAILED,
    REFUNDED,
    PARTIALLY_REFUNDED
}
