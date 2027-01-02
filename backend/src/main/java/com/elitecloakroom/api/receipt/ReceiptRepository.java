package com.elitecloakroom.api.receipt;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student take the owner's user ID, through the payment and its booking; another
 * student's receipt looks like one that does not exist. {@code ...ForSystem...} reads are for the
 * server. No {@code findById}, {@code findAll} or {@code delete}; receipts are never changed.
 */
public interface ReceiptRepository extends Repository<Receipt, UUID> {

    Receipt save(Receipt receipt);

    String OWNED =
            " exists (select 1 from com.elitecloakroom.api.payment.Payment p,"
                    + " com.elitecloakroom.api.booking.Booking b where p.id = r.paymentId"
                    + " and b.id = p.bookingId and b.userId = :userId)";

    /** A receipt of this user. */
    @Query("select r from Receipt r where r.id = :id and" + OWNED)
    Optional<Receipt> findByIdForOwner(@Param("id") UUID id, @Param("userId") UUID userId);

    /** The receipt of a payment of this user, if it was issued. */
    @Query("select r from Receipt r where r.paymentId = :paymentId and" + OWNED)
    Optional<Receipt> findByPaymentIdForOwner(
            @Param("paymentId") UUID paymentId, @Param("userId") UUID userId);

    /** The receipts of this user, the newest first (D10). */
    @Query("select r from Receipt r where" + OWNED + " order by r.issuedAt desc, r.id desc")
    List<Receipt> findForOwner(@Param("userId") UUID userId);

    /** Without an owner check: for the server. */
    @Query("select r from Receipt r where r.paymentId = :paymentId")
    Optional<Receipt> findForSystemByPaymentId(@Param("paymentId") UUID paymentId);
}
