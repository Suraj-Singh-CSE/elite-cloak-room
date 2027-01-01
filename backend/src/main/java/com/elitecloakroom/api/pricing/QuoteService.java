package com.elitecloakroom.api.pricing;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingItem;
import com.elitecloakroom.api.booking.BookingItemRepository;
import com.elitecloakroom.api.booking.BookingPriceLine;
import com.elitecloakroom.api.booking.BookingPriceLineRepository;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.BookingTransitionException;
import com.elitecloakroom.api.booking.StatusActor;
import com.elitecloakroom.api.settings.BusinessSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prices a booking with {@link PricingEngine} and stores the price as the booking's snapshot.
 * Called by the booking API (part 3.3); it has no address of its own.
 *
 * <p>Everything happens in one transaction: the booking row is locked, its price lines and items
 * are replaced, and its subtotal, discount, total, settings version and expiry are set, together
 * with the audit event. If anything fails, nothing is changed.
 */
@Service
public class QuoteService {

    private final PricingEngine engine;
    private final BookingRepository bookings;
    private final BookingItemRepository items;
    private final BookingPriceLineRepository lines;
    private final AuditLog auditLog;
    private final Clock clock;
    private final BusinessSettings settings;
    private final BookingQuoteProperties properties;

    QuoteService(
            PricingEngine engine,
            BookingRepository bookings,
            BookingItemRepository items,
            BookingPriceLineRepository lines,
            AuditLog auditLog,
            Clock clock,
            BusinessSettings settings,
            BookingQuoteProperties properties) {
        this.engine = engine;
        this.bookings = bookings;
        this.items = items;
        this.lines = lines;
        this.auditLog = auditLog;
        this.clock = clock;
        this.settings = settings;
        this.properties = properties;
    }

    /**
     * Prices the booking of this user again and stores the price, valid for {@code
     * app.booking.quote-valid-for}.
     *
     * <p>The plan, the location, the extra weeks and packing come from the booking; the add-ons and
     * the pick-up date are passed in. A booking that was AWAITING_PAYMENT goes back to DRAFT (the
     * only way {@link Booking} allows a new price); the caller moves it to AWAITING_PAYMENT again
     * when the student pays, and a new Razorpay order is made for the new total.
     *
     * @param userId the student who asks; the booking must be theirs
     * @param booking a booking loaded with an owner-scoped method; it is read again and locked here
     * @param addOns item id to quantity on top of the plan; empty for none
     * @param pickupDate the pick-up date in business.timeZone
     * @return the stored price
     * @throws PricingException if a choice is not allowed; nothing is changed
     * @throws BookingTransitionException if the booking is neither DRAFT nor AWAITING_PAYMENT
     * @throws IllegalArgumentException if the booking is not this user's
     */
    @Transactional
    public Quote quote(
            UUID userId, Booking booking, Map<String, Integer> addOns, LocalDate pickupDate) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(booking, "booking");
        if (!userId.equals(booking.getUserId())) {
            throw new IllegalArgumentException("The booking is not this user's");
        }
        Booking locked =
                bookings.findByIdAndUserIdForUpdate(booking.getId(), userId)
                        .orElseThrow(
                                () ->
                                        new IllegalArgumentException(
                                                "The booking is not this user's"));
        BookingStatus status = locked.getStatus();
        if (status != BookingStatus.DRAFT) {
            // Only AWAITING_PAYMENT may go back to DRAFT to be priced again.
            status.checkMoveTo(BookingStatus.DRAFT);
        }

        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, settings.business().timeZone());
        Quote quote =
                engine.quote(
                        new PricingInput(
                                locked.getPlan(),
                                locked.getLocationId(),
                                new LinkedHashMap<>(addOns),
                                locked.hasPacking(),
                                locked.getExtraWeeks(),
                                pickupDate,
                                false),
                        today);

        // Both deletes clear the persistence context, so the locked booking is saved (merged)
        // below. The row lock lasts until the end of the transaction.
        UUID bookingId = locked.getId();
        lines.deleteByBookingId(bookingId);
        items.deleteByBookingId(bookingId);

        if (status == BookingStatus.AWAITING_PAYMENT) {
            locked.moveTo(BookingStatus.DRAFT, StatusActor.STUDENT, "Priced again", now);
        }
        locked.recordQuote(
                quote.subtotalPaise(),
                quote.discountPaise(),
                quote.settingsVersion(),
                now.plus(properties.quoteValidFor()),
                now);
        Booking saved = bookings.save(locked);

        List<BookingItem> newItems = new ArrayList<>();
        for (Quote.Item item : quote.items()) {
            newItems.add(
                    new BookingItem(
                            bookingId,
                            item.itemId(),
                            item.source(),
                            item.quantity(),
                            item.unitPricePaise()));
        }
        items.saveAll(newItems);

        List<BookingPriceLine> newLines = new ArrayList<>();
        for (int position = 0; position < quote.lines().size(); position++) {
            Quote.Line line = quote.lines().get(position);
            newLines.add(
                    new BookingPriceLine(
                            bookingId,
                            position,
                            line.kind(),
                            line.label(),
                            line.quantity(),
                            line.unitPaise()));
        }
        lines.saveAll(newLines);

        auditLog.record(
                AuditEventType.BOOKING_QUOTED,
                userId,
                null,
                null,
                Map.of("bookingId", saved.getId(), "totalPaise", quote.totalPaise()));
        return quote;
    }
}
