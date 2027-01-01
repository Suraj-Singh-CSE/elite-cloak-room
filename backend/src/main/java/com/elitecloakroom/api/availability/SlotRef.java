package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.booking.VisitKind;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One place in one time slot: a kind, a date in Asia/Kolkata and an id of {@code visits.timeSlots}.
 */
public record SlotRef(VisitKind kind, LocalDate date, String slotId) {

    public SlotRef {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(slotId, "slotId");
    }

    @Override
    public String toString() {
        return kind + " " + date + " " + slotId;
    }
}
