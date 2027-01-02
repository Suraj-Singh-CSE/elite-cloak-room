package com.elitecloakroom.api.payment;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student take the owner's user ID and return nothing for a booking of someone else.
 * Methods named {@code ...ForSystem...} do not check the owner: they are for the verified webhook,
 * which knows only the Razorpay ids. Never call them with an id from a student's request. There is
 * deliberately no {@code delete}.
 */
public interface PaymentRepository extends Repository<Payment, UUID> {

    Payment save(Payment payment);

    /**
     * The payments of a booking of this user, the oldest first: those of the booking itself and
     * those of its charges ({@link Payment#getChargeId()} tells them apart).
     */
    @Query(
            "select p from Payment p where p.bookingId = :bookingId and exists"
                    + " (select 1 from com.elitecloakroom.api.booking.Booking b"
                    + " where b.id = p.bookingId and b.userId = :userId)"
                    + " order by p.createdAt, p.id")
    List<Payment> findByBookingIdForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** The payments of the booking itself (not of its charges) of this user, the oldest first. */
    @Query(
            "select p from Payment p where p.bookingId = :bookingId and p.chargeId is null and"
                    + " exists (select 1 from com.elitecloakroom.api.booking.Booking b"
                    + " where b.id = p.bookingId and b.userId = :userId)"
                    + " order by p.createdAt, p.id")
    List<Payment> findBookingPaymentsForOwner(
            @Param("bookingId") UUID bookingId, @Param("userId") UUID userId);

    /** The payments of a charge of a booking of this user, the oldest first. */
    @Query(
            "select p from Payment p where p.chargeId = :chargeId and exists"
                    + " (select 1 from com.elitecloakroom.api.booking.Booking b"
                    + " where b.id = p.bookingId and b.userId = :userId)"
                    + " order by p.createdAt, p.id")
    List<Payment> findByChargeIdForOwner(
            @Param("chargeId") UUID chargeId, @Param("userId") UUID userId);

    /** One payment of a booking of this user, if it is theirs (a receipt download, D10). */
    @Query(
            "select p from Payment p where p.id = :id and exists"
                    + " (select 1 from com.elitecloakroom.api.booking.Booking b"
                    + " where b.id = p.bookingId and b.userId = :userId)")
    Optional<Payment> findByIdForOwner(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Without an owner check, locked until the transaction ends: for the verified webhook. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.providerOrderId = :orderId")
    Optional<Payment> findForSystemByProviderOrderIdForUpdate(@Param("orderId") String orderId);

    /** Without an owner check: for the verified webhook. */
    @Query("select p from Payment p where p.providerPaymentId = :paymentId")
    Optional<Payment> findForSystemByProviderPaymentId(@Param("paymentId") String paymentId);

    /** Without an owner check: for the server and staff. The payments of a charge. */
    @Query("select p from Payment p where p.chargeId = :chargeId order by p.createdAt, p.id")
    List<Payment> findForSystemByChargeId(@Param("chargeId") UUID chargeId);

    /**
     * Without an owner check, locked until the transaction ends: for {@code Receipts}, so that two
     * receipts for one payment are never issued at once. Never with an id from a request.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findForSystemByIdForUpdate(@Param("id") UUID id);

    /** Without an owner check: for the server and staff. */
    @Query("select p from Payment p where p.bookingId = :bookingId order by p.createdAt, p.id")
    List<Payment> findForSystemByBookingId(@Param("bookingId") UUID bookingId);
}
