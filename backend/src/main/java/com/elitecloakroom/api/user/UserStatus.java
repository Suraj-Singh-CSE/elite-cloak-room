package com.elitecloakroom.api.user;

/** Whether a user may log in. The database has the same list in {@code users_status_check}. */
public enum UserStatus {
    /** May log in, unless {@code locked_until} is still in the future. */
    ACTIVE,
    /** Locked by staff or after too many failures, until it is unlocked. */
    LOCKED,
    /** Switched off. */
    DISABLED
}
