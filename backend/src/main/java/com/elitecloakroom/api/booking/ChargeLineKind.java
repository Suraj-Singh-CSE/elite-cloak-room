package com.elitecloakroom.api.booking;

/**
 * What a line of a {@link BookingCharge} is for. The database has the same list in {@code
 * booking_charge_lines_kind_check}. A charge has no discount lines.
 */
public enum ChargeLineKind {
    EXTRA_WEEKS,
    SHORT_NOTICE_FEE,
    SAME_DAY_FEE
}
