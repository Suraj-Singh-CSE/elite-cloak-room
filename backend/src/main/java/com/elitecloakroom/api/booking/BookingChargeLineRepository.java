package com.elitecloakroom.api.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Reads for a student take the owner's user ID; see {@link BookingRepository}. */
public interface BookingChargeLineRepository extends Repository<BookingChargeLine, UUID> {

    <S extends BookingChargeLine> List<S> saveAll(Iterable<S> lines);

    /** The lines of a charge of a booking of this user, in order; none of another user. */
    @Query(
            "select l from BookingChargeLine l where l.chargeId = :chargeId and exists"
                    + " (select 1 from BookingCharge c, Booking b where c.id = l.chargeId"
                    + " and b.id = c.bookingId and b.userId = :userId)"
                    + " order by l.position")
    List<BookingChargeLine> findByChargeIdForOwner(
            @Param("chargeId") UUID chargeId, @Param("userId") UUID userId);

    /** Without an owner check: for the server (receipts) and staff. */
    @Query("select l from BookingChargeLine l where l.chargeId = :chargeId order by l.position")
    List<BookingChargeLine> findForSystemByChargeId(@Param("chargeId") UUID chargeId);
}
