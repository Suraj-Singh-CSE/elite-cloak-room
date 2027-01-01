package com.elitecloakroom.api.booking;

/**
 * Who changed the status of a booking, for its timeline. The database has the same list in {@code
 * booking_status_events_actor_check}.
 */
public enum StatusActor {
    /** The student, through the booking API. */
    STUDENT,
    /** The server by itself, such as the expiry job. */
    SYSTEM,
    /** A member of the team (Staff app, later). */
    STAFF,
    /** A signed Razorpay webhook. */
    WEBHOOK
}
