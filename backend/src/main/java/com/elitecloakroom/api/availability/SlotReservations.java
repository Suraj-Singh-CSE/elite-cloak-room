package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.availability.SlotNotBookableException.Refusal;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.Visit;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitSlotCounterRepository;
import com.elitecloakroom.api.booking.VisitStatus;
import com.elitecloakroom.api.settings.BusinessSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes and gives back places in time slots, for the booking API (part 3.3). Every method checks
 * the calendar before it reserves ({@link VisitCalendar}), then uses the single-statement counter
 * of {@link VisitSlotCounterRepository}, so a slot is never oversold, however many students try at
 * once.
 *
 * <h2>When a booking holds its places</h2>
 *
 * A visit holds a place while its booking is in one of {@link #HOLDING_STATUSES} and the visit is
 * {@link VisitStatus#SCHEDULED}; {@link #heldBy} says which place. So:
 *
 * <ul>
 *   <li>DRAFT → AWAITING_PAYMENT (the quote): reserve the pick-up, and the return if one was
 *       chosen. A FULL slot refuses the quote; the student picks another slot.
 *   <li>AWAITING_PAYMENT → DRAFT (priced again), EXPIRED or CANCELLED: release.
 *   <li>AWAITING_PAYMENT → CONFIRMED: keep. CONFIRMED → CANCELLED: release.
 *   <li>Changing the date or slot of a held visit: {@link #move} (the new place first, then the old
 *       one given back, in one transaction; if the new one is full, the old one is kept).
 *   <li>Adding a return later (after "Decide later"): reserve it; removing it: release it.
 *   <li>A visit that is DONE, MISSED or CANCELLED holds nothing any more. A past counter is left as
 *       it is: it is history, and nobody can book that slot again.
 * </ul>
 *
 * <h2>Retries cannot reserve twice</h2>
 *
 * Call {@link #sync} with the place the booking held <em>before</em> the change and the place it
 * holds <em>after</em> (both from {@link #heldBy}), inside the same transaction that saves the
 * booking and its visits. Then:
 *
 * <ul>
 *   <li>A request that is sent again after it worked finds the booking already changed: before and
 *       after are the same, and nothing happens ({@link Outcome#UNCHANGED}).
 *   <li>Two copies of a request at the same moment both load the same version of the booking; the
 *       second save fails its {@code @Version} check and rolls back, with its counter change,
 *       because the counter joins the transaction of the caller.
 *   <li>A request that fails after reserving rolls back the place with everything else.
 * </ul>
 *
 * The counter therefore always equals the number of visits that hold a place. Never call {@link
 * #reserve} or {@link #release} for a booking outside such a transaction.
 */
@Service
public class SlotReservations {

    /** The booking statuses in which a scheduled visit holds its place. */
    public static final Set<BookingStatus> HOLDING_STATUSES =
            Set.copyOf(
                    EnumSet.of(
                            BookingStatus.AWAITING_PAYMENT,
                            BookingStatus.CONFIRMED,
                            BookingStatus.PICKED_UP,
                            BookingStatus.IN_STORAGE,
                            BookingStatus.OUT_FOR_DELIVERY));

    /** What a reservation did. */
    public enum Outcome {
        /** A place was taken (or, for a move, the new place taken and the old one given back). */
        RESERVED,
        /** The place was given back. */
        RELEASED,
        /** Nothing to do: the booking already holds exactly this. */
        UNCHANGED,
        /** The slot is full. Nothing changed; a place held before is still held. */
        FULL
    }

    private final VisitCalendar calendar;
    private final VisitSlotCounterRepository counters;
    private final int capacity;
    private final Clock clock;

    SlotReservations(
            VisitCalendar calendar,
            VisitSlotCounterRepository counters,
            BusinessSettings settings,
            Clock clock) {
        this.calendar = calendar;
        this.counters = counters;
        this.capacity = settings.visits().slotCapacity();
        this.clock = clock;
    }

    /**
     * The place a visit holds, or empty if it holds none (see the class comment). Use it for both
     * sides of {@link #sync}.
     */
    public static Optional<SlotRef> heldBy(BookingStatus status, Visit visit) {
        if (visit == null
                || !HOLDING_STATUSES.contains(status)
                || visit.getStatus() != VisitStatus.SCHEDULED) {
            return Optional.empty();
        }
        return Optional.of(new SlotRef(visit.getKind(), visit.getVisitDate(), visit.getSlotId()));
    }

    /**
     * Makes the booking hold {@code after} instead of {@code before}: reserves, moves, releases or
     * does nothing. Idempotent when called as the class comment says.
     *
     * @param before the place held before the change, or {@code null}
     * @param after the place to hold after the change, or {@code null}
     * @param pickupDate the pick-up date, when {@code after} is a return
     * @throws SlotNotBookableException if the calendar refuses {@code after}; nothing changed
     * @throws IllegalArgumentException if the two places are of different kinds
     */
    @Transactional
    public Outcome sync(SlotRef before, SlotRef after, LocalDate pickupDate) {
        if (Objects.equals(before, after)) {
            return Outcome.UNCHANGED;
        }
        if (after == null) {
            return release(before) ? Outcome.RELEASED : Outcome.UNCHANGED;
        }
        if (before == null) {
            return reserve(after, pickupDate);
        }
        return move(before, after, pickupDate);
    }

    /**
     * Takes one place, after the calendar allowed it.
     *
     * @param pickupDate required for a return, ignored for a pick-up
     * @return {@link Outcome#RESERVED} or {@link Outcome#FULL}
     * @throws SlotNotBookableException if the calendar refuses the slot; nothing changed
     */
    @Transactional
    public Outcome reserve(SlotRef wanted, LocalDate pickupDate) {
        Instant now = clock.instant();
        check(wanted, pickupDate, now);
        boolean taken =
                counters.reserve(wanted.kind(), wanted.date(), wanted.slotId(), capacity, now);
        return taken ? Outcome.RESERVED : Outcome.FULL;
    }

    /**
     * Gives one place back. Not checked against the calendar: a place can always be given back.
     *
     * @return whether a place was given back (false if the counter was already 0)
     */
    @Transactional
    public boolean release(SlotRef held) {
        Objects.requireNonNull(held, "held");
        return counters.release(held.kind(), held.date(), held.slotId(), clock.instant());
    }

    /**
     * Moves a held place to another date or slot of the same kind in one transaction: the new place
     * is taken first, then the old one given back. If the new slot is full, nothing changes.
     *
     * @return {@link Outcome#RESERVED}, {@link Outcome#FULL}, or {@link Outcome#UNCHANGED} if the
     *     two are the same
     * @throws SlotNotBookableException if the calendar refuses the new slot; nothing changed
     */
    @Transactional
    public Outcome move(SlotRef held, SlotRef wanted, LocalDate pickupDate) {
        Objects.requireNonNull(held, "held");
        Objects.requireNonNull(wanted, "wanted");
        if (held.kind() != wanted.kind()) {
            throw new IllegalArgumentException("A place moves only within its kind");
        }
        if (held.equals(wanted)) {
            return Outcome.UNCHANGED;
        }
        Outcome outcome = reserve(wanted, pickupDate);
        if (outcome == Outcome.RESERVED) {
            release(held);
        }
        return outcome;
    }

    private void check(SlotRef wanted, LocalDate pickupDate, Instant now) {
        Objects.requireNonNull(wanted, "wanted");
        if (wanted.kind() == VisitKind.RETURN) {
            Objects.requireNonNull(pickupDate, "A return needs the pick-up date");
        }
        SlotState state =
                calendar.slotState(wanted.kind(), wanted.date(), wanted.slotId(), pickupDate, now)
                        .orElseThrow(() -> new SlotNotBookableException(Refusal.UNKNOWN_SLOT));
        if (!state.isOpen()) {
            throw new SlotNotBookableException(Refusal.of(state));
        }
    }
}
