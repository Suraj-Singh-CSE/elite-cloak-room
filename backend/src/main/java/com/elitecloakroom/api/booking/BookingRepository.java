package com.elitecloakroom.api.booking;

import jakarta.persistence.LockModeType;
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
public interface BookingRepository extends Repository<Booking, UUID> {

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
}
