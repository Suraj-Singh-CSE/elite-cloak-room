package com.elitecloakroom.api.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student take the owner's user ID and return nothing for a booking of someone else.
 * Methods named {@code ...ForSystem...} do not check the owner; see {@link BookingRepository}.
 */
public interface VisitRepository extends Repository<Visit, UUID> {

    Visit save(Visit visit);

    /** The pick-up and the return of a booking of this user, the pick-up first. */
    @Query(
            "select v from Visit v where v.bookingId = :bookingId and exists"
                    + " (select 1 from Booking b where b.id = v.bookingId and b.userId = :userId)"
                    + " order by v.kind")
    List<Visit> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** Without an owner check: for the server and staff only, never with input from a student. */
    @Query("select v from Visit v where v.bookingId = :bookingId order by v.kind")
    List<Visit> findForSystemByBookingId(@Param("bookingId") UUID bookingId);
}
