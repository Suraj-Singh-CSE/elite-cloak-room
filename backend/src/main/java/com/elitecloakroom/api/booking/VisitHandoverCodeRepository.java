package com.elitecloakroom.api.booking;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Only {@link HandoverCodes} uses this. Reads for a student take the owner's user ID, through the
 * visit and its booking; {@code ...ForSystem...} reads are for staff checks. No {@code findAll}, no
 * {@code delete}: a code goes with its visit.
 */
interface VisitHandoverCodeRepository extends Repository<VisitHandoverCode, UUID> {

    VisitHandoverCode save(VisitHandoverCode code);

    /** The code of a visit of this user, if any. */
    @Query(
            "select h from VisitHandoverCode h where h.visitId = :visitId and exists"
                    + " (select 1 from Visit v, Booking b where v.id = h.visitId"
                    + " and b.id = v.bookingId and b.userId = :userId)")
    Optional<VisitHandoverCode> findByVisitIdForOwner(
            @Param("visitId") UUID visitId, @Param("userId") UUID userId);

    /**
     * Without an owner check, locked until the transaction ends: for a check by staff, so that
     * parallel wrong tries are all counted. Use it only inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from VisitHandoverCode h where h.visitId = :visitId")
    Optional<VisitHandoverCode> findForSystemByVisitIdForUpdate(@Param("visitId") UUID visitId);
}
