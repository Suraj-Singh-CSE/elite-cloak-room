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
public interface BookingItemRepository extends Repository<BookingItem, UUID> {

    /** Items of the plan first, then add-ons, each by item id. */
    String ORDER =
            " order by case i.source"
                    + " when com.elitecloakroom.api.booking.BookingItemSource.PLAN_INCLUDED then 0"
                    + " else 1 end, i.itemId";

    BookingItem save(BookingItem item);

    <S extends BookingItem> List<S> saveAll(Iterable<S> items);

    /** The items of a booking of this user: those of the plan first, then the add-ons. */
    @Query(
            "select i from BookingItem i where i.bookingId = :bookingId and exists"
                    + " (select 1 from Booking b where b.id = i.bookingId and b.userId = :userId)"
                    + ORDER)
    List<BookingItem> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** Without an owner check: for the server only, never with input from a student. */
    @Query("select i from BookingItem i where i.bookingId = :bookingId" + ORDER)
    List<BookingItem> findForSystemByBookingId(@Param("bookingId") UUID bookingId);

    /**
     * Deletes the items of a booking, before they are written again with a new price. Load the
     * booking with an owner-scoped method first.
     *
     * @return how many were deleted
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from BookingItem i where i.bookingId = :bookingId")
    int deleteByBookingId(@Param("bookingId") UUID bookingId);
}
