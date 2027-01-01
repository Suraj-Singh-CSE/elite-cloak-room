package com.elitecloakroom.api.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads for a student take the owner's user ID and return nothing for a booking of someone else.
 * Methods named {@code ...ForSystem...} do not check the owner; see {@link BookingRepository}.
 */
public interface BookingPriceLineRepository extends Repository<BookingPriceLine, UUID> {

    BookingPriceLine save(BookingPriceLine line);

    <S extends BookingPriceLine> List<S> saveAll(Iterable<S> lines);

    /** The lines of a booking of this user, in their order. */
    @Query(
            "select l from BookingPriceLine l where l.bookingId = :bookingId and exists"
                    + " (select 1 from Booking b where b.id = l.bookingId and b.userId = :userId)"
                    + " order by l.position")
    List<BookingPriceLine> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** Without an owner check: for the server only (the invoice job, staff). */
    @Query("select l from BookingPriceLine l where l.bookingId = :bookingId order by l.position")
    List<BookingPriceLine> findForSystemByBookingId(@Param("bookingId") UUID bookingId);

    /**
     * Deletes the lines of a booking, before it is priced again. Load the booking with an
     * owner-scoped method first.
     *
     * @return how many were deleted
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from BookingPriceLine l where l.bookingId = :bookingId")
    int deleteByBookingId(@Param("bookingId") UUID bookingId);
}
