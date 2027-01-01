package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hibernate.annotations.Immutable;

/**
 * One change of a booking's status, for the timeline of D2: a row of {@code booking_status_events}.
 * Made only by {@link Booking#moveTo} and {@link Booking#cancel} (and {@link Booking}'s constructor
 * for the first one) and stored only by {@link BookingRepository#save}; there is no other way to
 * write one, and rows never change.
 *
 * <p>The id comes from a sequence, not from an identity column: Hibernate would insert an identity
 * row at once, before the booking it refers to. It gives the order of the events of a booking.
 */
@Entity
@Immutable
@Table(name = "booking_status_events")
public class BookingStatusEvent {

    static final int MAX_NOTE = 120;

    /** One line, no control characters, and no run of 9 digits (a phone or card number). */
    private static final Pattern NOTE = Pattern.compile("(?!.*\\d{9})[^\\p{Cntrl}]{1,120}");

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "booking_status_events_id")
    @SequenceGenerator(
            name = "booking_status_events_id",
            sequenceName = "booking_status_events_id_seq",
            allocationSize = 1)
    private Long id;

    @Column(nullable = false, updatable = false)
    private UUID bookingId;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private BookingStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private BookingStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private StatusActor actor;

    @Column(updatable = false)
    private String note;

    @Column(nullable = false, updatable = false)
    private Instant occurredAt;

    /** For Hibernate only. */
    protected BookingStatusEvent() {}

    BookingStatusEvent(
            UUID bookingId,
            BookingStatus fromStatus,
            BookingStatus toStatus,
            StatusActor actor,
            String note,
            Instant occurredAt) {
        if (note != null && (!note.equals(note.strip()) || !NOTE.matcher(note).matches())) {
            throw new IllegalArgumentException("A timeline note must be short plain text");
        }
        this.bookingId = Objects.requireNonNull(bookingId, "bookingId");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus");
        this.actor = Objects.requireNonNull(actor, "actor");
        this.note = note;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
    }

    /** The order of the events of a booking. Never shown to people. */
    public Long getId() {
        return id;
    }

    public UUID getBookingId() {
        return bookingId;
    }

    /** The status before, or {@code null} for the first event (the booking was made). */
    public BookingStatus getFromStatus() {
        return fromStatus;
    }

    public BookingStatus getToStatus() {
        return toStatus;
    }

    public StatusActor getActor() {
        return actor;
    }

    /** A short text written in the code, or {@code null}. */
    public String getNote() {
        return note;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    @Override
    public String toString() {
        return "BookingStatusEvent[bookingId="
                + bookingId
                + ", "
                + fromStatus
                + " -> "
                + toStatus
                + ", actor="
                + actor
                + "]";
    }
}
