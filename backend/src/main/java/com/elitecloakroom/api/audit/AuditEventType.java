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
    ROLE_CHANGED
}
