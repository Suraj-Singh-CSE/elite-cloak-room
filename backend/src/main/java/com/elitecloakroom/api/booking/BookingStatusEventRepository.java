package com.elitecloakroom.api.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads the timeline of a booking. There is deliberately no {@code save}: events are stored only by
 * {@link BookingRepository#save}, with the status change they describe, and never changed.
 */
public interface BookingStatusEventRepository extends Repository<BookingStatusEvent, Long> {

    /** The events of a booking of this user, the oldest first; none for another user's booking. */
    @Query(
            "select e from BookingStatusEvent e where e.bookingId = :bookingId and exists"
                    + " (select 1 from Booking b where b.id = e.bookingId and b.userId = :userId)"
                    + " order by e.id")
    List<BookingStatusEvent> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** Without an owner check: for the server and staff only, never with input from a student. */
    @Query("select e from BookingStatusEvent e where e.bookingId = :bookingId order by e.id")
    List<BookingStatusEvent> findForSystemByBookingId(@Param("bookingId") UUID bookingId);
}
