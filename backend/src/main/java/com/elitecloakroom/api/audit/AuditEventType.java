package com.elitecloakroom.api.audit;

/**
 * What happened. The database has the same list in {@code audit_events_type_check}: a new type
 * needs a migration, and {@code SchemaListsTest} fails until both lists are the same.
 */
public enum AuditEventType {
    SIGN_UP,
    PHONE_VERIFIED,
    EMAIL_VERIFIED,
    OTP_SENT,
    OTP_FAILED,
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    LOGOUT,
    REFRESH_TOKEN_REUSED,
    SESSION_REVOKED,
    PASSWORD_CHANGED,
    ACCOUNT_LOCKED,
    ACCOUNT_UNLOCKED,
    ACCOUNT_DISABLED,
    PROFILE_UPDATED,
    ROLE_CHANGED,
    // Bookings, payments and addresses, since part 3.0 (V3).
    BOOKING_CREATED,
    BOOKING_UPDATED,
    BOOKING_QUOTED,
    BOOKING_CONFIRMED,
    BOOKING_STATUS_CHANGED,
    BOOKING_CANCELLED,
    BOOKING_EXPIRED,
    PAYMENT_ORDER_CREATED,
    PAYMENT_CAPTURED,
    PAYMENT_FAILED,
    PAYMENT_REFUNDED,
    /** A Razorpay webhook with a missing or wrong signature. */
    WEBHOOK_REJECTED,
    ADDRESS_CREATED,
    ADDRESS_UPDATED,
    ADDRESS_ARCHIVED
}
