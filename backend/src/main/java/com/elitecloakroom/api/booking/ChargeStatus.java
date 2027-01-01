package com.elitecloakroom.api.booking;

/**
 * Where a {@link BookingCharge} is. The database has the same list in {@code
 * booking_charges_status_check}. Only {@link #PENDING_PAYMENT} can change, to one of the others;
 * they are final.
 */
public enum ChargeStatus {
    /** Priced; a Razorpay order may exist. At most one per booking. */
    PENDING_PAYMENT,
    /** The signed webhook confirmed the payment; the booking was changed. */
    PAID,
    /** Given up by the student, or replaced by a new charge. */
    CANCELLED,
    /** Not paid before its price expired. */
    EXPIRED;

    public boolean isFinal() {
        return this != PENDING_PAYMENT;
    }
}
