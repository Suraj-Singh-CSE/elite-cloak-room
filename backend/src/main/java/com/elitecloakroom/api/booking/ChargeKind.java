package com.elitecloakroom.api.booking;

/**
 * What a {@link BookingCharge} pays for. The database has the same list in {@code
 * booking_charges_kind_check}.
 */
public enum ChargeKind {
    /** More weeks of storage (D4). */
    EXTEND_STORAGE,
    /** A return booked after the end of storage, which adds weeks (D3). */
    RETURN_CHANGE
}
