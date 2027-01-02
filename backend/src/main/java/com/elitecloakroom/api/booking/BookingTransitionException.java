package com.elitecloakroom.api.booking;

/**
 * A change of status that {@link BookingStatus} does not allow, or a change that the current status
 * does not allow, such as a new price for a confirmed booking. A mistake in the code or a request
 * that came too late; the message names statuses only.
 */
public class BookingTransitionException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final BookingStatus from;
    private final BookingStatus to;

    BookingTransitionException(BookingStatus from, BookingStatus to) {
        super("A booking cannot go from " + from + " to " + to);
        this.from = from;
        this.to = to;
    }

    BookingTransitionException(BookingStatus current, String what) {
        super("A booking in " + current + " cannot " + what);
        this.from = current;
        this.to = null;
    }

    public BookingStatus getFrom() {
        return from;
    }

    /** The status that was refused, or {@code null} if the refusal was not a change of status. */
    public BookingStatus getTo() {
        return to;
    }
}
