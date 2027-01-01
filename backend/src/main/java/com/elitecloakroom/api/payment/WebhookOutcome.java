package com.elitecloakroom.api.payment;

/**
 * What became of a verified webhook. The database has the same list in {@code
 * payment_webhook_events_outcome_check}.
 */
public enum WebhookOutcome {
    /** It changed a payment or a booking. */
    PROCESSED,
    /** Nothing to do, such as an event type we do not use. */
    IGNORED,
    /** It could not be handled; see the log. */
    FAILED
}
