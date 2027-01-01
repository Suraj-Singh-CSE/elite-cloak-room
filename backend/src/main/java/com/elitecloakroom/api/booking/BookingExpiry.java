package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.availability.SlotRef;
import com.elitecloakroom.api.availability.SlotReservations;
import com.elitecloakroom.api.payment.PaymentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ends prices that were not paid and drafts that were left, for {@link BookingExpiryJob}. Safe to
 * run twice, and on several servers at once.
 *
 * <h2>Prices</h2>
 *
 * A booking AWAITING_PAYMENT whose {@code quote_expires_at} is older than {@code
 * app.booking.payment-grace} (15 minutes, so a UPI payment started just before the expiry can still
 * be confirmed) and that has no payment AUTHORIZED or CAPTURED goes back to <b>DRAFT</b>, and its
 * places are released: the student can price it again with one click, and keeps what they filled
 * in. The audit event is {@code BOOKING_EXPIRED} with {@code stage: price} and {@code status:
 * DRAFT}.
 *
 * <h2>Drafts</h2>
 *
 * A DRAFT not changed for {@code app.booking.draft-expires-after} (30 days) becomes <b>EXPIRED</b>
 * ({@code BOOKING_EXPIRED}, {@code stage: draft}). A draft holds no places.
 *
 * <h2>Why it cannot cross a payment</h2>
 *
 * Each booking is handled in a transaction of its own. It is claimed with {@code select ... for
 * update skip locked} (a row held by a student's change, a payment being started, the webhook or
 * another server's job is skipped and tried at the next run), then read with {@link
 * BookingRepository#findForSystemByIdForUpdate} and checked again under that lock. The webhook
 * locks the payment and then the same booking row: if it confirms first, the booking is CONFIRMED
 * and the job leaves it alone; if the job commits first, the webhook finds a DRAFT and refunds the
 * payment in full ({@code booking-not-payable}), because the places were given back.
 */
@Service
public class BookingExpiry {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiry.class);

    private final BookingRepository bookings;
    private final VisitRepository visits;
    private final PaymentRepository payments;
    private final SlotReservations slots;
    private final AuditLog audit;
    private final BookingApiProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    BookingExpiry(
            BookingRepository bookings,
            VisitRepository visits,
            PaymentRepository payments,
            SlotReservations slots,
            AuditLog audit,
            BookingApiProperties properties,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.bookings = bookings;
        this.visits = visits;
        this.payments = payments;
        this.slots = slots;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** What one run did. */
    public record Result(int pricesExpired, int draftsExpired) {}

    /** Handles up to {@code app.booking.expiry-job.batch} bookings of each kind. */
    public Result run() {
        int batch = properties.expiryJob().batch();
        int prices = 0;
        while (prices < batch
                && Boolean.TRUE.equals(transaction.execute(status -> expireOnePrice()))) {
            prices++;
        }
        int drafts = 0;
        while (drafts < batch
                && Boolean.TRUE.equals(transaction.execute(status -> expireOneDraft()))) {
            drafts++;
        }
        if (prices > 0 || drafts > 0) {
            log.info("Bookings expired. prices={} drafts={}", prices, drafts);
        }
        return new Result(prices, drafts);
    }

    /**
     * @return whether a booking was moved back to DRAFT; false when none is left
     */
    private boolean expireOnePrice() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.paymentGrace());
        Optional<UUID> claimed = bookings.claimExpiredQuoteForSystem(cutoff);
        if (claimed.isEmpty()) {
            return false;
        }
        Booking booking = bookings.findForSystemByIdForUpdate(claimed.get()).orElseThrow();
        boolean stillDue =
                booking.getStatus() == BookingStatus.AWAITING_PAYMENT
                        && booking.getQuoteExpiresAt() != null
                        && booking.getQuoteExpiresAt().isBefore(cutoff)
                        && payments.findForSystemByBookingId(booking.getId()).stream()
                                .noneMatch(
                                        payment ->
                                                BookingService.IN_PROGRESS.contains(
                                                        payment.getStatus()));
        if (!stillDue) {
            // Cannot happen in the same transaction as the claim; stop this run rather than loop.
            return false;
        }
        List<SlotRef> held =
                visits.findForSystemByBookingId(booking.getId()).stream()
                        .map(visit -> SlotReservations.heldBy(booking.getStatus(), visit))
                        .flatMap(Optional::stream)
                        .toList();
        booking.moveTo(BookingStatus.DRAFT, StatusActor.SYSTEM, "Price expired", now);
        bookings.save(booking);
        for (SlotRef place : held) {
            slots.sync(place, null, null);
        }
        audit.record(
                AuditEventType.BOOKING_EXPIRED,
                booking.getUserId(),
                null,
                null,
                Map.of(
                        "bookingId",
                        booking.getId(),
                        "stage",
                        "price",
                        "status",
                        BookingStatus.DRAFT,
                        "placesReleased",
                        held.size()));
        log.info("Unpaid price expired, booking back to draft. bookingId={}", booking.getId());
        return true;
    }

    /**
     * @return whether a draft was expired; false when none is left
     */
    private boolean expireOneDraft() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.draftExpiresAfter());
        Optional<UUID> claimed = bookings.claimStaleDraftForSystem(cutoff);
        if (claimed.isEmpty()) {
            return false;
        }
        Booking booking = bookings.findForSystemByIdForUpdate(claimed.get()).orElseThrow();
        if (booking.getStatus() != BookingStatus.DRAFT
                || !booking.getUpdatedAt().isBefore(cutoff)) {
            return false;
        }
        booking.moveTo(BookingStatus.EXPIRED, StatusActor.SYSTEM, "Draft left unused", now);
        bookings.save(booking);
        audit.record(
                AuditEventType.BOOKING_EXPIRED,
                booking.getUserId(),
                null,
                null,
                Map.of(
                        "bookingId",
                        booking.getId(),
                        "stage",
                        "draft",
                        "status",
                        BookingStatus.EXPIRED));
        log.info("Draft expired. bookingId={}", booking.getId());
        return true;
    }
}
