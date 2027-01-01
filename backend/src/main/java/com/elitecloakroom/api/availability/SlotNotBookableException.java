package com.elitecloakroom.api.availability;

import java.util.Objects;

/**
 * The calendar refuses a slot that someone tried to reserve: nothing was reserved. Part 3.3 turns
 * it into a 409 (or 400 for {@link Refusal#UNKNOWN_SLOT}) with an {@code ErrorReason}.
 */
public class SlotNotBookableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the slot cannot be booked. */
    public enum Refusal {
        /** The slot id is not in {@code visits.timeSlots}. */
        UNKNOWN_SLOT,
        /** See {@link SlotState#PAST}. */
        PAST,
        /** See {@link SlotState#OUTSIDE_WINDOW}. */
        OUTSIDE_WINDOW,
        /** See {@link SlotState#CLOSED}. */
        CLOSED,
        /** See {@link SlotState#TOO_SOON}. */
        TOO_SOON;

        static Refusal of(SlotState state) {
            return switch (state) {
                case PAST -> PAST;
                case OUTSIDE_WINDOW -> OUTSIDE_WINDOW;
                case CLOSED -> CLOSED;
                case TOO_SOON -> TOO_SOON;
                case AVAILABLE, FULL ->
                        throw new IllegalArgumentException("The calendar allows " + state);
            };
        }
    }

    private final Refusal refusal;

    SlotNotBookableException(Refusal refusal) {
        super("The slot cannot be booked: " + refusal);
        this.refusal = Objects.requireNonNull(refusal, "refusal");
    }

    public Refusal refusal() {
        return refusal;
    }
}
