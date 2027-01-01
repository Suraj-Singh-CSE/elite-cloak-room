package com.elitecloakroom.api.booking;

/**
 * A pick-up or a return (drop-off) at the student's address. The database has the same list in
 * {@code visits_kind_check} and {@code visit_slot_counters_kind_check}.
 */
public enum VisitKind {
    PICKUP,
    RETURN
}
