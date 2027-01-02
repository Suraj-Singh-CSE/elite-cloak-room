package com.elitecloakroom.api.receipt;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Reads for a student take the owner's user ID; see {@link ReceiptRepository}. */
public interface ReceiptLineRepository extends Repository<ReceiptLine, UUID> {

    <S extends ReceiptLine> List<S> saveAll(Iterable<S> lines);

    /** The lines of a receipt of this user, in order; none of another user. */
    @Query(
            "select l from ReceiptLine l where l.receiptId = :receiptId and exists"
                    + " (select 1 from Receipt r, com.elitecloakroom.api.payment.Payment p,"
                    + " com.elitecloakroom.api.booking.Booking b where r.id = l.receiptId"
                    + " and p.id = r.paymentId and b.id = p.bookingId and b.userId = :userId)"
                    + " order by l.position")
    List<ReceiptLine> findByReceiptIdForOwner(
            @Param("receiptId") UUID receiptId, @Param("userId") UUID userId);

    /** Without an owner check: for the server. */
    @Query("select l from ReceiptLine l where l.receiptId = :receiptId order by l.position")
    List<ReceiptLine> findForSystemByReceiptId(@Param("receiptId") UUID receiptId);
}
