package com.elitecloakroom.api.availability;

/**
 * Whether a date, or a time slot on a date, can be booked. {@link #AVAILABLE} and {@link #FULL}
 * need the counters; the others follow from the calendar alone ({@link VisitCalendar}).
 *
 * <p>When several apply, the first in this order wins: {@link #PAST}, {@link #OUTSIDE_WINDOW},
 * {@link #CLOSED}, {@link #TOO_SOON}, then {@link #FULL} or {@link #AVAILABLE}.
 */
public enum SlotState {
    /** Can be booked: a place is left. */
    AVAILABLE,
    /** Every place is taken. */
    FULL,
    /** The date is before today, or the slot has already started. */
    PAST,
    /** A closed date or weekday ({@code app.booking.closed-dates}, {@code closed-weekdays}). */
    CLOSED,
    /**
     * Not enough notice: today without same-day visits, a date before {@code
     * visits.freeFromDaysAhead} without a short-notice price, or a slot that starts within {@code
     * app.booking.same-day-lead-time}.
     */
    TOO_SOON,
    /**
     * Outside the window of the kind: a pick-up after the horizon, or a return that is not between
     * the day after the pick-up and the end of the longest storage.
     */
    OUTSIDE_WINDOW;

    /** Whether the calendar allows a booking, before looking at the counters. */
    public boolean isOpen() {
        return this == AVAILABLE || this == FULL;
    }
}
