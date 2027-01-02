package com.elitecloakroom.api.booking;

/**
 * The plan of a booking. Only {@link #BASIC} is built in Phase 3; {@link #GROUP} and {@link
 * #CUSTOM} are in the database list ({@code bookings_plan_check}) already, so Phase 3b adds them
 * without changing stored rows. Code of Phase 3 must refuse them.
 */
public enum BookingPlan {
    BASIC,
    /** Phase 3b, not built. */
    GROUP,
    /** Phase 3b, not built. */
    CUSTOM
}
