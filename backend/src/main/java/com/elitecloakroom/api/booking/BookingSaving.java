package com.elitecloakroom.api.booking;

/**
 * The {@code save} of {@link BookingRepository}, replaced so that it also stores the status changes
 * the booking recorded ({@link BookingStatusEvent}) in the same transaction.
 */
interface BookingSaving {

    /**
     * Stores a new booking or the changes of an existing one (merged if it is detached), then its
     * status events not stored yet, in the order they happened.
     *
     * @return the managed booking
     */
    Booking save(Booking booking);
}
