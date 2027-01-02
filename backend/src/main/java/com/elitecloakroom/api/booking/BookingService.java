package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.address.Address;
import com.elitecloakroom.api.address.AddressRepository;
import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.availability.SlotNotBookableException;
import com.elitecloakroom.api.availability.SlotRef;
import com.elitecloakroom.api.availability.SlotReservations;
import com.elitecloakroom.api.availability.SlotState;
import com.elitecloakroom.api.availability.VisitCalendar;
import com.elitecloakroom.api.booking.BookingViews.AddressText;
import com.elitecloakroom.api.booking.BookingViews.BookingPage;
import com.elitecloakroom.api.booking.BookingViews.BookingSummary;
import com.elitecloakroom.api.booking.BookingViews.BookingView;
import com.elitecloakroom.api.booking.BookingViews.ItemView;
import com.elitecloakroom.api.booking.BookingViews.PatchRequest;
import com.elitecloakroom.api.booking.BookingViews.PaymentView;
import com.elitecloakroom.api.booking.BookingViews.PriceLineView;
import com.elitecloakroom.api.booking.BookingViews.ReturnChoice;
import com.elitecloakroom.api.booking.BookingViews.VisitChoice;
import com.elitecloakroom.api.booking.BookingViews.VisitView;
import com.elitecloakroom.api.payment.Payment;
import com.elitecloakroom.api.payment.PaymentRepository;
import com.elitecloakroom.api.payment.PaymentStatus;
import com.elitecloakroom.api.pricing.PricingEngine;
import com.elitecloakroom.api.pricing.PricingException;
import com.elitecloakroom.api.pricing.Quote;
import com.elitecloakroom.api.pricing.QuoteService;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.Location;
import com.elitecloakroom.api.settings.BusinessSettings.LocationStatus;
import com.elitecloakroom.api.settings.BusinessSettings.TimeSlot;
import com.elitecloakroom.api.web.ApiRefusal;
import com.elitecloakroom.api.web.ApiRefusal.FieldProblem;
import com.elitecloakroom.api.web.InputText;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The booking addresses of part 3.3: make a draft, read, change, price and cancel it. Every method
 * takes the caller's user ID and reads only with the owner-scoped methods of the repositories, so a
 * booking or an address of another student is not found: it answers exactly like one that does not
 * exist.
 *
 * <h2>The lifecycle</h2>
 *
 * <pre>
 * create ──► DRAFT ──(quote)──► AWAITING_PAYMENT ──(signed webhook, part 3.4)──► CONFIRMED
 *              ▲                    │
 *              └─(change, or price expired + grace: BookingExpiry)─┘
 * DRAFT untouched for app.booking.draft-expires-after ──► EXPIRED
 * DRAFT, AWAITING_PAYMENT ──(cancel)──► CANCELLED
 * </pre>
 *
 * <ul>
 *   <li>{@link #quote} is the only way to AWAITING_PAYMENT: it prices the booking with {@link
 *       QuoteService} and reserves its places with {@link SlotReservations#sync}, in one
 *       transaction. A full slot rolls all of it back.
 *   <li>A change of a booking that waits for payment moves it back to DRAFT and releases its places
 *       in the same transaction, so a price is always for what the student sees.
 *   <li>Every change, price and cancel sends the {@code version} the client last read; another one
 *       answers 409 {@code booking-changed}. The row is locked ({@code select ... for update})
 *       while it is changed, so the check cannot race.
 *   <li>A booking with a payment on its way (authorised or captured) is not changed, priced again
 *       or cancelled: 409 {@code payment-in-progress}. The webhook decides first.
 * </ul>
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    /** Bookings that count for {@code app.booking.max-open-bookings}. */
    static final Set<BookingStatus> OPEN =
            Set.copyOf(EnumSet.of(BookingStatus.DRAFT, BookingStatus.AWAITING_PAYMENT));

    /** Money is on its way or taken: the booking waits for the webhook. */
    static final Set<PaymentStatus> IN_PROGRESS =
            Set.copyOf(EnumSet.of(PaymentStatus.AUTHORIZED, PaymentStatus.CAPTURED));

    static final int MAX_NOTE = 500;
    static final int MAX_ADD_ONS = 20;
    static final int MAX_PAGE = 50;
    static final String CANCEL_REASON = "Cancelled by the student";

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    /** Dates further than this from today are refused before any calendar arithmetic. */
    private static final int MAX_DAYS_FROM_TODAY = 730;

    /**
     * @param created whether a new draft was made (201) or an open one given back (200)
     */
    public record Created(BookingView booking, boolean created) {}

    private final BookingRepository bookings;
    private final VisitRepository visits;
    private final BookingItemRepository items;
    private final BookingPriceLineRepository lines;
    private final PaymentRepository payments;
    private final AddressRepository addresses;
    private final BookingReferences references;
    private final PricingEngine engine;
    private final QuoteService quotes;
    private final SlotReservations slots;
    private final VisitCalendar calendar;
    private final BusinessSettings settings;
    private final AuditLog audit;
    private final BookingApiProperties properties;
    private final JdbcClient jdbc;
    private final EntityManager entityManager;
    private final Clock clock;

    BookingService(
            BookingRepository bookings,
            VisitRepository visits,
            BookingItemRepository items,
            BookingPriceLineRepository lines,
            PaymentRepository payments,
            AddressRepository addresses,
            BookingReferences references,
            PricingEngine engine,
            QuoteService quotes,
            SlotReservations slots,
            VisitCalendar calendar,
            BusinessSettings settings,
            AuditLog audit,
            BookingApiProperties properties,
            JdbcClient jdbc,
            EntityManager entityManager,
            Clock clock) {
        this.bookings = bookings;
        this.visits = visits;
        this.items = items;
        this.lines = lines;
        this.payments = payments;
        this.addresses = addresses;
        this.references = references;
        this.engine = engine;
        this.quotes = quotes;
        this.slots = slots;
        this.calendar = calendar;
        this.settings = settings;
        this.audit = audit;
        this.properties = properties;
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    // --- Create ----------------------------------------------------------------------------------

    /**
     * A new DRAFT of the Basic plan at a live location, at step 1, with the items of the plan; or,
     * with {@code resumeDraft}, the newest draft of the same plan and location if there is one. At
     * most {@code app.booking.max-open-bookings} bookings in DRAFT or AWAITING_PAYMENT.
     */
    @Transactional
    public Created create(
            UUID userId, BookingViews.CreateRequest body, InetAddress ip, String userAgent) {
        List<FieldProblem> problems = new ArrayList<>();
        BookingPlan plan = plan(body == null ? null : body.plan(), problems);
        String locationId = body == null ? null : body.locationId();
        if (locationId == null || locationId.isBlank()) {
            problems.add(new FieldProblem("locationId", "is required"));
        }
        if (!problems.isEmpty()) {
            throw ApiRefusal.invalid(problems);
        }
        if (plan != BookingPlan.BASIC) {
            throw BookingErrors.planNotAvailable();
        }
        checkLocation("locationId", locationId);

        // One student's creates run one after another, so two at once cannot pass the limit.
        lockUser(userId);
        if (Boolean.TRUE.equals(body.resumeDraft())) {
            Optional<Booking> open =
                    bookings
                            .findFirstByUserIdAndStatusAndPlanAndLocationIdOrderByUpdatedAtDescIdDesc(
                                    userId, BookingStatus.DRAFT, plan, locationId);
            if (open.isPresent()) {
                return new Created(view(open.get(), userId), false);
            }
        }
        if (bookings.countByUserIdAndStatusIn(userId, OPEN) >= properties.maxOpenBookings()) {
            throw BookingErrors.tooManyDrafts();
        }

        Instant now = clock.instant();
        Booking booking =
                new Booking(
                        references.newReference(),
                        userId,
                        plan,
                        locationId,
                        settings.storage().includedDays(),
                        now);
        booking.changeDraftStep(1, now);
        booking = bookings.save(booking);
        items.saveAll(itemRows(booking.getId(), engine.itemsFor(plan, Map.of())));
        audit.record(
                AuditEventType.BOOKING_CREATED,
                userId,
                ip,
                userAgent,
                Map.of("bookingId", booking.getId(), "plan", plan));
        log.info("Booking created. bookingId={}", booking.getId());
        return new Created(view(booking, userId), true);
    }

    // --- Read ------------------------------------------------------------------------------------

    /** The caller's booking, or 404. */
    @Transactional(readOnly = true)
    public BookingView get(UUID userId, UUID bookingId) {
        Booking booking =
                bookings.findByIdAndUserId(bookingId, userId).orElseThrow(ApiRefusal::notFound);
        return view(booking, userId);
    }

    /**
     * The caller's bookings, the newest first.
     *
     * @param before the id of the last booking of the previous page, or {@code null}
     */
    @Transactional(readOnly = true)
    public BookingPage list(UUID userId, int limit, UUID before) {
        List<Booking> page;
        if (before == null) {
            page = bookings.findByUserIdOrderByCreatedAtDescIdDesc(userId, Limit.of(limit + 1));
        } else {
            Booking last =
                    bookings.findByIdAndUserId(before, userId)
                            .orElseThrow(() -> ApiRefusal.invalid("before", "is not a booking"));
            page =
                    bookings.findByUserIdBefore(
                            userId, last.getCreatedAt(), last.getId(), Limit.of(limit + 1));
        }
        boolean more = page.size() > limit;
        if (more) {
            page = page.subList(0, limit);
        }
        Map<UUID, Visit> pickups = new LinkedHashMap<>();
        if (!page.isEmpty()) {
            for (Visit visit :
                    visits.findByBookingIdsForOwner(
                            page.stream().map(Booking::getId).toList(), userId)) {
                if (visit.getKind() == VisitKind.PICKUP) {
                    pickups.put(visit.getBookingId(), visit);
                }
            }
        }
        List<BookingSummary> summaries = new ArrayList<>();
        for (Booking booking : page) {
            Visit pickup = pickups.get(booking.getId());
            boolean priced = priced(booking);
            summaries.add(
                    new BookingSummary(
                            booking.getId(),
                            booking.getReference(),
                            booking.getVersion(),
                            booking.getStatus(),
                            booking.getPlan(),
                            booking.getLocationId(),
                            booking.getDraftStep(),
                            pickup == null ? null : pickup.getVisitDate(),
                            pickup == null ? null : pickup.getSlotId(),
                            priced ? booking.getTotalPaise() : null,
                            booking.getQuoteExpiresAt(),
                            booking.getCreatedAt(),
                            booking.getUpdatedAt()));
        }
        return new BookingPage(summaries, more ? page.getLast().getId() : null);
    }

    // --- Change ----------------------------------------------------------------------------------

    /**
     * Changes a draft. A booking that waits for payment goes back to DRAFT first, and its places
     * are released in the same transaction; it must be priced again. Everything is checked before
     * anything is changed.
     */
    @Transactional
    public BookingView change(
            UUID userId, UUID bookingId, PatchRequest body, InetAddress ip, String userAgent) {
        if (body == null) {
            throw ApiRefusal.invalid("version", "is required");
        }
        Instant now = clock.instant();
        Booking booking = lockOwned(userId, bookingId);
        checkVersion(booking, body.version());
        BookingStatus before = booking.getStatus();
        requireChangeable(booking, userId, BookingErrors::notEditable);
        Map<VisitKind, Visit> current = visitsOf(bookingId, userId);
        Map<VisitKind, SlotRef> held = held(before, current);

        // 1. The fields on their own.
        List<FieldProblem> problems = new ArrayList<>();
        Map<String, Integer> addOns = addOns(body.addOns(), problems);
        String note =
                InputText.optionalText("customerNote", body.customerNote(), MAX_NOTE, problems);
        if (body.draftStep() != null && (body.draftStep() < 1 || body.draftStep() > 5)) {
            problems.add(new FieldProblem("draftStep", "must be from 1 to 5"));
        }
        LocalDate today = calendar.today(now);
        PlannedVisit pickup =
                body.pickup() == null
                        ? null
                        : planned(VisitKind.PICKUP, body.pickup(), today, problems);
        ReturnChoice returnChoice = body.returnChoice();
        boolean decideLater =
                returnChoice != null && Boolean.TRUE.equals(returnChoice.decideLater());
        PlannedVisit dropOff = null;
        Integer manualExtraWeeks = null;
        if (returnChoice != null) {
            if (decideLater) {
                manualExtraWeeks =
                        returnChoice.extraWeeks() == null ? 0 : returnChoice.extraWeeks();
                if (manualExtraWeeks < 0 || manualExtraWeeks > settings.storage().maxExtraWeeks()) {
                    problems.add(
                            new FieldProblem(
                                    "return.extraWeeks",
                                    "must be from 0 to " + settings.storage().maxExtraWeeks()));
                }
            } else {
                dropOff =
                        planned(
                                VisitKind.RETURN,
                                new VisitChoice(
                                        returnChoice.date(),
                                        returnChoice.slotId(),
                                        returnChoice.addressId()),
                                today,
                                problems);
            }
        }
        if (!problems.isEmpty()) {
            throw ApiRefusal.invalid(problems);
        }

        // 2. Against the settings, the calendar and the caller's addresses.
        List<Quote.Item> newItems = null;
        if (addOns != null) {
            try {
                newItems = engine.itemsFor(booking.getPlan(), addOns);
            } catch (PricingException refused) {
                throw BookingErrors.pricing(refused.getFailure());
            }
        }
        if (Boolean.TRUE.equals(body.packing()) && !settings.features().packing()) {
            throw BookingErrors.packingNotAvailable();
        }
        Address pickupAddress = null;
        if (pickup != null) {
            pickupAddress = ownedActiveAddress(userId, pickup.addressId());
            checkSlot(VisitKind.PICKUP, pickup.date(), pickup.slotId(), null, now);
        }
        LocalDate pickupDate =
                pickup != null
                        ? pickup.date()
                        : Optional.ofNullable(current.get(VisitKind.PICKUP))
                                .map(Visit::getVisitDate)
                                .orElse(null);
        Address returnAddress = null;
        if (dropOff != null) {
            if (pickupDate == null) {
                throw BookingErrors.pickupRequired();
            }
            returnAddress = ownedActiveAddress(userId, dropOff.addressId());
            checkSlot(VisitKind.RETURN, dropOff.date(), dropOff.slotId(), pickupDate, now);
        } else if (!decideLater && pickup != null && current.containsKey(VisitKind.RETURN)) {
            // A new pick-up date moves the window of the return that was chosen before.
            Visit kept = current.get(VisitKind.RETURN);
            checkSlot(VisitKind.RETURN, kept.getVisitDate(), kept.getSlotId(), pickupDate, now);
        }

        // 3. Apply. Replacing the items clears the persistence context, so it comes first and the
        // booking and its visits are read again (still locked by this transaction).
        if (newItems != null) {
            items.deleteByBookingId(bookingId);
            items.saveAll(itemRows(bookingId, newItems));
            booking = lockOwned(userId, bookingId);
            current = visitsOf(bookingId, userId);
        }
        if (before == BookingStatus.AWAITING_PAYMENT) {
            booking.moveTo(BookingStatus.DRAFT, StatusActor.STUDENT, "Changed before payment", now);
        }
        if (body.packing() != null) {
            booking.changePacking(body.packing(), now);
        }
        if (body.customerNote() != null) {
            booking.changeCustomerNote(note, now);
        }
        if (body.whatsappUpdates() != null) {
            booking.changeWhatsappUpdates(body.whatsappUpdates(), now);
        }
        if (body.draftStep() != null) {
            booking.changeDraftStep(body.draftStep(), now);
        }
        if (pickup != null) {
            place(bookingId, VisitKind.PICKUP, pickup, pickupAddress, current, now);
        }
        if (dropOff != null) {
            place(bookingId, VisitKind.RETURN, dropOff, returnAddress, current, now);
        } else if (decideLater) {
            Visit removed = current.remove(VisitKind.RETURN);
            if (removed != null) {
                visits.delete(removed);
            }
            booking.changeStorage(manualExtraWeeks, now);
        }
        Visit returnVisit = current.get(VisitKind.RETURN);
        if (returnVisit != null) {
            booking.changeStorage(
                    calendar.extraWeeksFor(pickupDate, returnVisit.getVisitDate()), now);
        }
        // The version changes with every change, also one of the visits or items only.
        entityManager.lock(booking, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        bookings.save(booking);

        // 4. A booking that waited for payment gives its places back.
        for (SlotRef place : held.values()) {
            slots.sync(place, null, null);
        }
        audit.record(
                AuditEventType.BOOKING_UPDATED,
                userId,
                ip,
                userAgent,
                Map.of(
                        "bookingId",
                        bookingId,
                        "backToDraft",
                        before == BookingStatus.AWAITING_PAYMENT));
        entityManager.flush();
        return view(booking, userId);
    }

    // --- Price -----------------------------------------------------------------------------------

    /**
     * Prices the booking with {@link QuoteService} and moves it to AWAITING_PAYMENT, reserving its
     * pick-up and (if chosen) its return with {@link SlotReservations#sync}, all in one
     * transaction: the only way to AWAITING_PAYMENT. A full slot or a refused date rolls everything
     * back (no price lines, the status as before). A booking that waits for payment already is
     * priced again and keeps its places.
     */
    @Transactional
    public BookingView quote(
            UUID userId, UUID bookingId, Long version, InetAddress ip, String userAgent) {
        Instant now = clock.instant();
        Booking booking = lockOwned(userId, bookingId);
        checkVersion(booking, version);
        BookingStatus before = booking.getStatus();
        requireChangeable(booking, userId, BookingErrors::notEditable);
        Map<VisitKind, Visit> current = visitsOf(bookingId, userId);
        Visit pickup = current.get(VisitKind.PICKUP);
        if (pickup == null) {
            throw BookingErrors.pickupRequired();
        }
        Map<VisitKind, SlotRef> held = held(before, current);
        LocalDate pickupDate = pickup.getVisitDate();
        if (before == BookingStatus.DRAFT) {
            // Clear reasons before pricing; SlotReservations checks again when it reserves.
            for (Visit visit : current.values()) {
                checkSlot(
                        visit.getKind(),
                        visit.getVisitDate(),
                        visit.getSlotId(),
                        visit.getKind() == VisitKind.RETURN ? pickupDate : null,
                        now);
            }
        }
        Map<String, Integer> addOns = new LinkedHashMap<>();
        for (BookingItem item : items.findByBookingIdForOwner(bookingId, userId)) {
            if (item.getSource() == BookingItemSource.ADD_ON) {
                addOns.put(item.getItemId(), item.getQuantity());
            }
        }

        try {
            quotes.quote(userId, booking, addOns, pickupDate);
        } catch (PricingException refused) {
            throw BookingErrors.pricing(refused.getFailure());
        } catch (BookingTransitionException refused) {
            throw BookingErrors.notEditable();
        }
        // QuoteService cleared the persistence context: read the booking again (still locked).
        booking = lockOwned(userId, bookingId);
        booking.moveTo(BookingStatus.AWAITING_PAYMENT, StatusActor.STUDENT, now);
        bookings.save(booking);
        for (Visit visit : visitsOf(bookingId, userId).values()) {
            SlotRef after =
                    SlotReservations.heldBy(BookingStatus.AWAITING_PAYMENT, visit).orElse(null);
            SlotReservations.Outcome outcome;
            try {
                outcome = slots.sync(held.get(visit.getKind()), after, pickupDate);
            } catch (SlotNotBookableException refused) {
                throw BookingErrors.slot(visit.getKind(), refused.refusal());
            }
            if (outcome == SlotReservations.Outcome.FULL) {
                throw BookingErrors.slotFull(visit.getKind());
            }
        }
        audit.record(
                AuditEventType.BOOKING_STATUS_CHANGED,
                userId,
                ip,
                userAgent,
                Map.of(
                        "bookingId",
                        bookingId,
                        "from",
                        before,
                        "to",
                        BookingStatus.AWAITING_PAYMENT));
        entityManager.flush();
        log.info("Booking priced and waiting for payment. bookingId={}", bookingId);
        return view(booking, userId);
    }

    // --- Cancel ----------------------------------------------------------------------------------

    /**
     * Cancels a DRAFT or a booking waiting for payment and releases its places. A paid booking
     * cannot be cancelled here in Phase 3: refunds follow the client's cancellation rules, which
     * are not confirmed yet (Phase 4).
     */
    @Transactional
    public BookingView cancel(
            UUID userId, UUID bookingId, Long version, InetAddress ip, String userAgent) {
        Instant now = clock.instant();
        Booking booking = lockOwned(userId, bookingId);
        checkVersion(booking, version);
        BookingStatus before = booking.getStatus();
        requireChangeable(booking, userId, BookingErrors::notCancellable);
        Map<VisitKind, Visit> current = visitsOf(bookingId, userId);
        Map<VisitKind, SlotRef> held = held(before, current);
        booking.cancel(CANCEL_REASON, StatusActor.STUDENT, now);
        bookings.save(booking);
        for (Visit visit : current.values()) {
            visit.changeStatus(VisitStatus.CANCELLED, now);
        }
        for (SlotRef place : held.values()) {
            slots.sync(place, null, null);
        }
        audit.record(
                AuditEventType.BOOKING_CANCELLED,
                userId,
                ip,
                userAgent,
                Map.of("bookingId", bookingId, "from", before));
        entityManager.flush();
        log.info("Booking cancelled by the student. bookingId={}", bookingId);
        return view(booking, userId);
    }

    // --- Helpers ---------------------------------------------------------------------------------

    /** A pick-up or return of a request, checked on its own. */
    private record PlannedVisit(LocalDate date, String slotId, UUID addressId) {}

    private Booking lockOwned(UUID userId, UUID bookingId) {
        return bookings.findByIdAndUserIdForUpdate(bookingId, userId)
                .orElseThrow(ApiRefusal::notFound);
    }

    private static void checkVersion(Booking booking, Long version) {
        if (version == null) {
            throw ApiRefusal.invalid("version", "is required");
        }
        if (!version.equals(booking.getVersion())) {
            throw BookingErrors.changed();
        }
    }

    /**
     * DRAFT and AWAITING_PAYMENT only, and not while a payment is on its way.
     *
     * @param refusal the answer for any other status
     */
    private void requireChangeable(Booking booking, UUID userId, Supplier<ApiRefusal> refusal) {
        if (!OPEN.contains(booking.getStatus())) {
            throw refusal.get();
        }
        boolean paying =
                payments.findByBookingIdForOwner(booking.getId(), userId).stream()
                        .anyMatch(payment -> IN_PROGRESS.contains(payment.getStatus()));
        if (paying) {
            throw BookingErrors.paymentInProgress();
        }
    }

    /** Serialises the writes of one student that have a limit (open bookings, addresses). */
    private void lockUser(UUID userId) {
        jdbc.sql("select id from users where id = :id for update")
                .param("id", userId)
                .query(UUID.class)
                .optional();
    }

    private Map<VisitKind, Visit> visitsOf(UUID bookingId, UUID userId) {
        Map<VisitKind, Visit> byKind = new EnumMap<>(VisitKind.class);
        for (Visit visit : visits.findByBookingIdForOwner(bookingId, userId)) {
            byKind.put(visit.getKind(), visit);
        }
        return byKind;
    }

    private static Map<VisitKind, SlotRef> held(
            BookingStatus status, Map<VisitKind, Visit> visits) {
        Map<VisitKind, SlotRef> held = new EnumMap<>(VisitKind.class);
        visits.forEach(
                (kind, visit) ->
                        SlotReservations.heldBy(status, visit)
                                .ifPresent(place -> held.put(kind, place)));
        return held;
    }

    private static BookingPlan plan(String value, List<FieldProblem> problems) {
        if (value == null || value.isEmpty()) {
            problems.add(new FieldProblem("plan", "is required"));
            return null;
        }
        for (BookingPlan plan : BookingPlan.values()) {
            if (plan.name().equals(value)) {
                return plan;
            }
        }
        problems.add(new FieldProblem("plan", "must be BASIC, GROUP or CUSTOM"));
        return null;
    }

    /** A known location that is live; an unknown one is a wrong field, one not live a 409. */
    private void checkLocation(String field, String locationId) {
        Location location =
                settings.locations().stream()
                        .filter(candidate -> candidate.id().equals(locationId))
                        .findFirst()
                        .orElseThrow(() -> ApiRefusal.invalid(field, "is not a known location"));
        if (location.status() != LocationStatus.LIVE) {
            throw BookingErrors.locationNotAvailable();
        }
    }

    /** The add-ons without those of quantity 0, or {@code null} if the field was left out. */
    private static Map<String, Integer> addOns(
            Map<String, Integer> requested, List<FieldProblem> problems) {
        if (requested == null) {
            return null;
        }
        if (requested.size() > MAX_ADD_ONS) {
            problems.add(new FieldProblem("addOns", "has too many entries"));
            return null;
        }
        Map<String, Integer> kept = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                problems.add(new FieldProblem("addOns", "needs a quantity for each item"));
                return null;
            }
            if (entry.getValue() != 0) {
                kept.put(entry.getKey(), entry.getValue());
            }
        }
        return kept;
    }

    private static PlannedVisit planned(
            VisitKind kind, VisitChoice choice, LocalDate today, List<FieldProblem> problems) {
        String field = BookingErrors.field(kind);
        LocalDate date = null;
        if (choice.date() == null || choice.date().isEmpty()) {
            problems.add(new FieldProblem(field + ".date", "is required"));
        } else {
            try {
                date =
                        ISO_DATE.matcher(choice.date()).matches()
                                ? LocalDate.parse(choice.date())
                                : null;
            } catch (DateTimeParseException notADate) {
                date = null;
            }
            if (date == null) {
                problems.add(new FieldProblem(field + ".date", "must be a date as YYYY-MM-DD"));
            } else if (Math.abs(ChronoUnit.DAYS.between(today, date)) > MAX_DAYS_FROM_TODAY) {
                problems.add(
                        new FieldProblem(
                                field + ".date",
                                "must be within " + MAX_DAYS_FROM_TODAY + " days of today"));
                date = null;
            }
        }
        if (choice.slotId() == null || choice.slotId().isEmpty()) {
            problems.add(new FieldProblem(field + ".slotId", "is required"));
        }
        if (choice.addressId() == null) {
            problems.add(new FieldProblem(field + ".addressId", "is required"));
        }
        return new PlannedVisit(date, choice.slotId(), choice.addressId());
    }

    /** The calendar must allow the slot; whether a place is left is decided when pricing. */
    private void checkSlot(
            VisitKind kind, LocalDate date, String slotId, LocalDate pickupDate, Instant now) {
        SlotState state =
                calendar.slotState(kind, date, slotId, pickupDate, now)
                        .orElseThrow(
                                () ->
                                        ApiRefusal.invalid(
                                                BookingErrors.field(kind) + ".slotId",
                                                "is not a time slot"));
        if (!state.isOpen()) {
            throw BookingErrors.slot(kind, state);
        }
    }

    /** An address of the caller that is not archived, at a live location. */
    private Address ownedActiveAddress(UUID userId, UUID addressId) {
        Address address =
                addresses
                        .findByIdAndUserId(addressId, userId)
                        .filter(found -> !found.isArchived())
                        .orElseThrow(BookingErrors::addressNotFound);
        boolean live =
                settings.locations().stream()
                        .anyMatch(
                                location ->
                                        location.id().equals(address.getLocationId())
                                                && location.status() == LocationStatus.LIVE);
        if (!live) {
            throw BookingErrors.locationNotAvailable();
        }
        return address;
    }

    /** Moves the visit of this kind, or plans it; its address text is copied from the address. */
    private void place(
            UUID bookingId,
            VisitKind kind,
            PlannedVisit planned,
            Address address,
            Map<VisitKind, Visit> current,
            Instant now) {
        Visit visit = current.get(kind);
        if (visit == null) {
            visit =
                    visits.save(
                            Visit.atSavedAddress(
                                    bookingId,
                                    kind,
                                    planned.date(),
                                    planned.slotId(),
                                    address,
                                    now));
            current.put(kind, visit);
        } else {
            visit.reschedule(planned.date(), planned.slotId(), now);
            visit.changeAddress(address, now);
        }
    }

    private static List<BookingItem> itemRows(UUID bookingId, List<Quote.Item> chosen) {
        List<BookingItem> rows = new ArrayList<>();
        for (Quote.Item item : chosen) {
            rows.add(
                    new BookingItem(
                            bookingId,
                            item.itemId(),
                            item.source(),
                            item.quantity(),
                            item.unitPricePaise()));
        }
        return rows;
    }

    /** A draft has no price to show (an old one may be left from before it went back). */
    private static boolean priced(Booking booking) {
        return booking.getStatus() != BookingStatus.DRAFT && booking.getSettingsVersion() != null;
    }

    /** The whole booking, read with the owner's user ID only. */
    BookingView view(Booking booking, UUID userId) {
        UUID bookingId = booking.getId();
        Map<VisitKind, Visit> byKind = visitsOf(bookingId, userId);
        List<ItemView> itemViews = new ArrayList<>();
        Map<String, Integer> addOns = new LinkedHashMap<>();
        for (BookingItem item : items.findByBookingIdForOwner(bookingId, userId)) {
            itemViews.add(new ItemView(item.getItemId(), item.getSource(), item.getQuantity()));
            if (item.getSource() == BookingItemSource.ADD_ON) {
                addOns.put(item.getItemId(), item.getQuantity());
            }
        }
        boolean priced = priced(booking);
        List<PriceLineView> priceLines =
                priced
                        ? lines.findByBookingIdForOwner(bookingId, userId).stream()
                                .map(
                                        line ->
                                                new PriceLineView(
                                                        line.getKind(),
                                                        line.getLabel(),
                                                        line.getQuantity(),
                                                        line.getUnitPaise(),
                                                        line.getAmountPaise()))
                                .collect(Collectors.toList())
                        : List.of();
        PaymentView payment =
                payments.findByBookingIdForOwner(bookingId, userId).stream()
                        .max(Comparator.comparing(Payment::getCreatedAt))
                        .map(
                                newest ->
                                        new PaymentView(
                                                newest.getStatus(),
                                                newest.getMethod(),
                                                newest.getAmountPaise(),
                                                newest.getRefundedPaise(),
                                                newest.getCapturedAt()))
                        .orElse(null);
        Visit pickup = byKind.get(VisitKind.PICKUP);
        return new BookingView(
                bookingId,
                booking.getReference(),
                booking.getVersion(),
                booking.getStatus(),
                booking.getPlan(),
                booking.getLocationId(),
                booking.getDraftStep(),
                booking.getStorageDays(),
                pickup == null
                        ? null
                        : pickup.getVisitDate().plusDays(booking.getStorageDays() - 1L),
                booking.getExtraWeeks(),
                booking.hasPacking(),
                booking.wantsWhatsappUpdates(),
                booking.getCustomerNote(),
                itemViews,
                addOns,
                visitView(pickup),
                visitView(byKind.get(VisitKind.RETURN)),
                priceLines,
                priced ? booking.getSubtotalPaise() : null,
                priced ? booking.getDiscountPaise() : null,
                priced ? booking.getTotalPaise() : null,
                booking.getCurrency(),
                priced ? booking.getQuoteExpiresAt() : null,
                payment,
                booking.getCreatedAt(),
                booking.getUpdatedAt(),
                booking.getConfirmedAt(),
                booking.getCancelledAt());
    }

    private VisitView visitView(Visit visit) {
        if (visit == null) {
            return null;
        }
        Optional<TimeSlot> slot = calendar.slot(visit.getSlotId());
        return new VisitView(
                visit.getKind(),
                visit.getVisitDate(),
                visit.getSlotId(),
                slot.map(TimeSlot::start).orElse(null),
                slot.map(TimeSlot::end).orElse(null),
                visit.getStatus(),
                visit.getAddressId(),
                AddressText.of(visit.getAddressKind(), visit.getLocationId(), visit.getAddress()));
    }
}
