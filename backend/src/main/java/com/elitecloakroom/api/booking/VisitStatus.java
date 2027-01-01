package com.elitecloakroom.api.booking;

/** The database has the same list in {@code visits_status_check}. */
public enum VisitStatus {
    SCHEDULED,
    DONE,
    /** Nobody was there in the slot. */
    MISSED,
    CANCELLED
}
