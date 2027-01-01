package com.elitecloakroom.api.booking;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where a booking is. The database has the same list in {@code bookings_status_check}. A status
 * changes only to one of {@link #next()}:
 *
 * <pre>
 * DRAFT            → AWAITING_PAYMENT, CANCELLED, EXPIRED
 * AWAITING_PAYMENT → CONFIRMED, DRAFT (priced again), CANCELLED, EXPIRED
 * CONFIRMED        → PICKED_UP, CANCELLED
 * PICKED_UP        → IN_STORAGE
 * IN_STORAGE       → OUT_FOR_DELIVERY
 * OUT_FOR_DELIVERY → DELIVERED, IN_STORAGE (the delivery failed)
 * DELIVERED, CANCELLED, EXPIRED: final
 * </pre>
 *
 * <p>CONFIRMED is reached only from the signed Razorpay webhook (part 3.4). A payment captured
 * after the booking EXPIRED or was CANCELLED does not revive it: it is refunded.
 */
public enum BookingStatus {
    /** Being filled in by the student. Nothing is reserved and nothing is paid. */
    DRAFT,
    /** Priced; a Razorpay order may exist. Waiting for the signed webhook. */
    AWAITING_PAYMENT,
    /** Paid, confirmed by the webhook. */
    CONFIRMED,
    PICKED_UP,
    IN_STORAGE,
    OUT_FOR_DELIVERY,
    DELIVERED,
    CANCELLED,
    /** Not paid in time. */
    EXPIRED;

    private static final Map<BookingStatus, Set<BookingStatus>> NEXT =
            new EnumMap<>(BookingStatus.class);

    static {
        allow(DRAFT, AWAITING_PAYMENT, CANCELLED, EXPIRED);
        allow(AWAITING_PAYMENT, CONFIRMED, DRAFT, CANCELLED, EXPIRED);
        allow(CONFIRMED, PICKED_UP, CANCELLED);
        allow(PICKED_UP, IN_STORAGE);
        allow(IN_STORAGE, OUT_FOR_DELIVERY);
        allow(OUT_FOR_DELIVERY, DELIVERED, IN_STORAGE);
        allow(DELIVERED);
        allow(CANCELLED);
        allow(EXPIRED);
    }

    private static void allow(BookingStatus from, BookingStatus... to) {
        Set<BookingStatus> next = EnumSet.noneOf(BookingStatus.class);
        next.addAll(List.of(to));
        NEXT.put(from, Collections.unmodifiableSet(next));
    }

    /** The statuses this one may change to. Empty for a final status. */
    public Set<BookingStatus> next() {
        return NEXT.get(this);
    }

    public boolean canMoveTo(BookingStatus target) {
        return next().contains(target);
    }

    /** No further change is possible. */
    public boolean isFinal() {
        return next().isEmpty();
    }

    /** Whether the student has paid and the booking is, or was, being served. */
    public boolean isPaid() {
        return switch (this) {
            case CONFIRMED, PICKED_UP, IN_STORAGE, OUT_FOR_DELIVERY, DELIVERED -> true;
            default -> false;
        };
    }

    /**
     * @throws BookingTransitionException if the change is not in the table
     */
    public void checkMoveTo(BookingStatus target) {
        if (target == null || !canMoveTo(target)) {
            throw new BookingTransitionException(this, target);
        }
    }
}
