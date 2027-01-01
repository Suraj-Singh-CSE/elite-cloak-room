package com.elitecloakroom.api.booking;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student take the owner's user ID, through the booking, and find nothing of another
 * student. Methods named {@code ...ForSystem...} do not check the owner; see {@link
 * BookingRepository}. There is deliberately no {@code findById}, {@code findAll} or {@code delete}.
 */
public interface BookingChargeRepository extends Repository<BookingCharge, UUID> {

    BookingCharge save(BookingCharge charge);

    /** The charge, if its booking belongs to this user. */
    @Query(
            "select c from BookingCharge c where c.id = :id and exists"
                    + " (select 1 from Booking b where b.id = c.bookingId and b.userId = :userId)")
    Optional<BookingCharge> findByIdForOwner(@Param("id") UUID id, @Param("userId") UUID userId);

    /** The same, locked until the transaction ends. Use it only inside a transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            "select c from BookingCharge c where c.id = :id and exists"
                    + " (select 1 from Booking b where b.id = c.bookingId and b.userId = :userId)")
    Optional<BookingCharge> findByIdForOwnerForUpdate(
            @Param("id") UUID id, @Param("userId") UUID userId);

    /** The charges of a booking of this user, the oldest first. */
    @Query(
            "select c from BookingCharge c where c.bookingId = :bookingId and exists"
                    + " (select 1 from Booking b where b.id = c.bookingId and b.userId = :userId)"
                    + " order by c.createdAt, c.id")
    List<BookingCharge> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** The charge of a booking of this user that waits for payment, if any (at most one). */
    @Query(
            "select c from BookingCharge c where c.bookingId = :bookingId"
                    + " and c.status = com.elitecloakroom.api.booking.ChargeStatus.PENDING_PAYMENT"
                    + " and exists (select 1 from Booking b where b.id = c.bookingId"
                    + " and b.userId = :userId)")
    Optional<BookingCharge> findPendingByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /**
     * Without an owner check, locked until the transaction ends: for the verified webhook, which
     * finds the charge through its payment. Use it only inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BookingCharge c where c.id = :id")
    Optional<BookingCharge> findForSystemByIdForUpdate(@Param("id") UUID id);

    /** Without an owner check: for the server and staff. */
    @Query("select c from BookingCharge c where c.id = :id")
    Optional<BookingCharge> findForSystemById(@Param("id") UUID id);

    /**
     * For an expiry job only: one charge waiting for payment whose price expired before {@code
     * cutoff} and that has no payment on its way (authorised or captured), locked until the
     * transaction ends; a row that another transaction holds is skipped.
     */
    @Query(
            nativeQuery = true,
            value =
                    "select c.id from booking_charges c where c.status = 'PENDING_PAYMENT'"
                            + " and c.quote_expires_at < :cutoff"
                            + " and not exists (select 1 from payments p where p.charge_id = c.id"
                            + " and p.status in ('AUTHORIZED', 'CAPTURED'))"
                            + " order by c.quote_expires_at, c.id limit 1"
                            + " for update of c skip locked")
    Optional<UUID> claimExpiredForSystem(@Param("cutoff") Instant cutoff);
}
