package com.elitecloakroom.api.booking;

/**
 * Why an item is in a booking. The database has the same list in {@code
 * booking_items_source_check}.
 */
public enum BookingItemSource {
    /** Part of the plan, paid by the plan line; its unit price is 0. */
    PLAN_INCLUDED,
    /** Paid on top of the plan (C2). */
    ADD_ON
}
