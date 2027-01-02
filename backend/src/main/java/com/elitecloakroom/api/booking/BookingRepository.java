package com.elitecloakroom.api.booking;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student always take the owner's user ID, so a booking of another student is never
 * found: it looks the same as one that does not exist (answer 404, not 403). There is deliberately
 * no {@code findById}, {@code findAll} or {@code delete}.
 *
 * <p>Methods named {@code ...ForSystem...} do not check the owner. They are for the server itself,
 * such as the Razorpay webhook, which finds the booking through its payment. Never call them with
 * an ID or a reference that came from a student's request.
 */
public interface BookingRepository extends Repository<Booking, UUID>, BookingSaving {

    /**
     * Stores the booking and, in the same transaction, every status change it recorded (see {@link
     * BookingSaving}). Call it after every {@link Booking#moveTo} or {@link Booking#cancel}, also
     * on a booking that is managed already: without it the commit fails.
     */
    @Override
    Booking save(Booking booking);

    /** The booking, if it belongs to this user. */
    Optional<Booking> findByIdAndUserId(UUID id, UUID userId);

    /** The booking with this Booking ID, if it belongs to this user. */
    Optional<Booking> findByReferenceAndUserId(String reference, UUID userId);

    /**
     * The same, but locks the row until the transaction ends ({@code select ... for update}), for a
     * change that must not run twice at once. Use it only inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id and b.userId = :userId")
    Optional<Booking> findByIdAndUserIdForUpdate(
            @Param("id") UUID id, @Param("userId") UUID userId);

    /** The bookings of a user, the newest first. */
    List<Booking> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Limit limit);

    /**
     * The bookings of a user created before the given one (the same time and a smaller id
     * included), the newest first: the next page of a list.
     */
    @Query(
            "select b from Booking b where b.userId = :userId and (b.createdAt < :createdAt"
                    + " or (b.createdAt = :createdAt and b.id < :id))"
                    + " order by b.createdAt desc, b.id desc")
    List<Booking> findByUserIdBefore(
            @Param("userId") UUID userId,
            @Param("createdAt") Instant createdAt,
            @Param("id") UUID id,
            Limit limit);

    /** How many bookings of this user are in one of these statuses. */
    long countByUserIdAndStatusIn(UUID userId, Collection<BookingStatus> statuses);

    /** The draft of this plan and location that the user changed last, to resume it. */
    Optional<Booking> findFirstByUserIdAndStatusAndPlanAndLocationIdOrderByUpdatedAtDescIdDesc(
            UUID userId, BookingStatus status, BookingPlan plan, String locationId);

    /** Whether any booking has this reference. Says nothing about its owner; used to make one. */
    boolean existsByReference(String reference);

    /** Without an owner check: for the server only, never with input from a student. */
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findForSystemById(@Param("id") UUID id);

    /**
     * Without an owner check, and locked until the transaction ends: for the webhook, which must
     * not confirm the same booking twice. Use it only inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findForSystemByIdForUpdate(@Param("id") UUID id);

    /**
     * For the expiry job only: one booking that waits for payment, whose price expired before
     * {@code cutoff} and that has no payment on its way (authorised or captured), locked until the
     * transaction ends. A row that another transaction holds (a student changing it, a payment
     * being started, the webhook, another server's job) is skipped, not waited for.
     */
    @Query(
            nativeQuery = true,
            value =
                    "select b.id from bookings b where b.status = 'AWAITING_PAYMENT'"
                            + " and b.quote_expires_at < :cutoff"
                            + " and not exists (select 1 from payments p where p.booking_id = b.id"
                            + " and p.status in ('AUTHORIZED', 'CAPTURED'))"
                            + " order by b.quote_expires_at, b.id limit 1"
                            + " for update of b skip locked")
    Optional<UUID> claimExpiredQuoteForSystem(@Param("cutoff") Instant cutoff);

    /**
     * For the expiry job only: one draft not changed since before {@code cutoff}, locked until the
     * transaction ends; rows that another transaction holds are skipped.
     */
    @Query(
            nativeQuery = true,
            value =
                    "select b.id from bookings b where b.status = 'DRAFT'"
                            + " and b.updated_at < :cutoff"
                            + " order by b.updated_at, b.id limit 1"
                            + " for update of b skip locked")
    Optional<UUID> claimStaleDraftForSystem(@Param("cutoff") Instant cutoff);
}
