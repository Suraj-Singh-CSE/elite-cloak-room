package com.elitecloakroom.api.auth;

/**
 * Why a session ended early. The database has the same list in {@code
 * sessions_revoke_reason_check}.
 */
public enum RevokeReason {
    /** The user logged out. */
    LOGOUT,
    /** Its refresh token was used once and replaced by a new session. */
    ROTATED,
    /** A token of the family was used again after rotation: it is treated as stolen. */
    REUSE_DETECTED,
    /** The password changed, which ends every other session. */
    PASSWORD_CHANGED,
    /** The account was locked or disabled. */
    ACCOUNT_LOCKED,
    /** Ended by staff. */
    ADMIN
}
