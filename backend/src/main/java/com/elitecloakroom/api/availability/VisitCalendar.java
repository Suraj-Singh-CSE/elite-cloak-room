package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.TimeSlot;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Which dates and time slots may be booked, from the settings alone: no database, and the time is
 * passed in, so every rule can be tested at any moment. Whether a place is left is {@link
 * SlotAvailability}'s job; what a date costs is the pricing engine's (part 3.1).
 *
 * <p>Every date is a local date in {@code business.timeZone} (Asia/Kolkata), whatever the time zone
 * of the server: at 20:00 UTC it is already the next day in India.
 *
 * <h2>Pick-up</h2>
 *
 * <ul>
 *   <li>From today up to today + {@code app.booking.pickup-horizon-days} (90), both included.
 *   <li>Today only if {@code features.sameDay} is on. A date from tomorrow up to the day before
 *       today + {@code visits.freeFromDaysAhead} only if {@code visits.shortNoticePaise} is set; a
 *       price that is not confirmed never reaches a student. Otherwise the first date is today +
 *       {@code freeFromDaysAhead}.
 * </ul>
 *
 * <h2>Return (drop-off)</h2>
 *
 * <ul>
 *   <li>From the day after the pick-up up to the last day of the longest storage: the pick-up date
 *       is storage day 1, so the included days end on pick-up + {@code storage.includedDays} − 1
 *       (C4: "60 days included, 15 May – 13 Jul"), and the last return date is that day + {@code
 *       storage.maxExtraWeeks} × 7.
 *   <li>The same notice rules as a pick-up, counted from today: a return is a visit too.
 *   <li>"Decide later" (C4) is no return visit at all; nothing here is needed for it.
 * </ul>
 *
 * <h2>Both</h2>
 *
 * <ul>
 *   <li>No visits on {@code app.booking.closed-dates} and {@code closed-weekdays}.
 *   <li>A time slot ({@code visits.timeSlots}) can be booked only if it starts at least {@code
 *       app.booking.same-day-lead-time} (2 hours) after now; one that has started is past.
 * </ul>
 */
@Component
public class VisitCalendar {

    private final ZoneId zone;
    private final List<TimeSlot> timeSlots;
    private final int freeFromDaysAhead;
    private final boolean shortNotice;
    private final boolean sameDay;
    private final int includedDays;
    private final int maxExtraWeeks;
    private final BookingCalendarProperties properties;

    public VisitCalendar(BusinessSettings settings, BookingCalendarProperties properties) {
        this.zone = settings.business().timeZone();
        this.timeSlots = settings.visits().timeSlots();
        this.freeFromDaysAhead = settings.visits().freeFromDaysAhead();
        this.shortNotice = settings.visits().shortNoticePaise() != null;
        this.sameDay = settings.features().sameDay();
        this.includedDays = settings.storage().includedDays();
        this.maxExtraWeeks = settings.storage().maxExtraWeeks();
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    /** The first and last date that the notice rules and the horizon allow, both included. */
    public record Window(LocalDate first, LocalDate last) {

        public boolean contains(LocalDate date) {
            return !date.isBefore(first) && !date.isAfter(last);
        }
    }

    /**
     * The return dates of a pick-up date, before the notice rules and closed dates.
     *
     * @param first the day after the pick-up
     * @param includedUntil the last day of the included storage days
     * @param last the last day with every extra week
     */
    public record ReturnWindow(LocalDate first, LocalDate includedUntil, LocalDate last) {

        public boolean contains(LocalDate date) {
            return !date.isBefore(first) && !date.isAfter(last);
        }
    }

    /**
     * What the calendar says about one date.
     *
     * @param state {@link SlotState#AVAILABLE} if the calendar allows the date (the counters and
     *     the slots of today may still refuse it), otherwise why not
     * @param daysAhead days from today (Asia/Kolkata); negative for a past date
     * @param notice the notice of a visit on this date; {@code null} for a past date
     * @param tooSoon the notice rules refuse the date (see {@link SlotState#TOO_SOON})
     * @param closed a closed date or weekday
     * @param insideIncludedDays returns only: on or before the last included storage day; {@code
     *     null} for a pick-up
     * @param extraWeeks returns only: the extra weeks this return date needs ({@link
     *     #extraWeeksFor}); {@code null} for a pick-up or a date outside the return window
     */
    public record DateFacts(
            LocalDate date,
            SlotState state,
            long daysAhead,
            NoticeKind notice,
            boolean tooSoon,
            boolean closed,
            Boolean insideIncludedDays,
            Integer extraWeeks) {}

    /** Today in Asia/Kolkata. */
    public LocalDate today(Instant now) {
        return LocalDate.ofInstant(now, zone);
    }

    public ZoneId zone() {
        return zone;
    }

    /** The time slots of every date, in the order of settings.json. */
    public List<TimeSlot> timeSlots() {
        return timeSlots;
    }

    public Optional<TimeSlot> slot(String slotId) {
        return timeSlots.stream().filter(slot -> slot.id().equals(slotId)).findFirst();
    }

    /** The first date that the notice rules allow, closed dates not counted. */
    public LocalDate firstBookableDate(Instant now) {
        LocalDate today = today(now);
        if (sameDay) {
            return today;
        }
        return shortNotice ? today.plusDays(1) : today.plusDays(freeFromDaysAhead);
    }

    /** The pick-up dates that the notice rules and the horizon allow, closed dates not counted. */
    public Window pickupWindow(Instant now) {
        LocalDate today = today(now);
        return new Window(firstBookableDate(now), today.plusDays(properties.pickupHorizonDays()));
    }

    /** The return dates of a pick-up date, before the notice rules and closed dates. */
    public ReturnWindow returnWindow(LocalDate pickupDate) {
        LocalDate includedUntil = pickupDate.plusDays(includedDays - 1L);
        return new ReturnWindow(
                pickupDate.plusDays(1), includedUntil, includedUntil.plusWeeks(maxExtraWeeks));
    }

    /**
     * The extra storage weeks that a return on {@code returnDate} needs: the days after the last
     * included day, divided by 7 and <b>rounded up</b>, so any part of a week is a whole week. The
     * pick-up date is storage day 1; with 60 included days, a pick-up on 15 May includes every day
     * up to 13 July: a return then or earlier needs 0 weeks, on 14–20 July 1 week, on 21 July 2.
     *
     * <p>Does not check {@code storage.maxExtraWeeks}: use {@link #returnWindow} or {@link
     * #dateFacts} for that.
     *
     * @throws IllegalArgumentException if the return is not after the pick-up
     */
    public int extraWeeksFor(LocalDate pickupDate, LocalDate returnDate) {
        if (!returnDate.isAfter(pickupDate)) {
            throw new IllegalArgumentException("A return comes after the pick-up");
        }
        long storageDays = ChronoUnit.DAYS.between(pickupDate, returnDate) + 1;
        long extraDays = Math.max(0, storageDays - includedDays);
        return Math.toIntExact((extraDays + 6) / 7);
    }

    /**
     * What the calendar says about a date.
     *
     * @param pickupDate the pick-up date of the booking; required for a return, ignored for a
     *     pick-up
     */
    public DateFacts dateFacts(VisitKind kind, LocalDate date, LocalDate pickupDate, Instant now) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(date, "date");
        LocalDate today = today(now);
        long daysAhead = ChronoUnit.DAYS.between(today, date);
        boolean past = daysAhead < 0;
        boolean tooSoon = !past && !noticeAllows(daysAhead);
        boolean closed = isClosed(date);

        Boolean inside = null;
        Integer extraWeeks = null;
        boolean inWindow;
        if (kind == VisitKind.PICKUP) {
            inWindow = daysAhead <= properties.pickupHorizonDays();
        } else {
            Objects.requireNonNull(pickupDate, "A return needs the pick-up date");
            ReturnWindow window = returnWindow(pickupDate);
            inWindow = window.contains(date);
            if (inWindow) {
                inside = !date.isAfter(window.includedUntil());
                extraWeeks = extraWeeksFor(pickupDate, date);
            }
        }

        SlotState state;
        if (past) {
            state = SlotState.PAST;
        } else if (!inWindow) {
            state = SlotState.OUTSIDE_WINDOW;
        } else if (closed) {
            state = SlotState.CLOSED;
        } else if (tooSoon) {
            state = SlotState.TOO_SOON;
        } else {
            state = SlotState.AVAILABLE;
        }
        NoticeKind notice = past ? null : NoticeKind.of(daysAhead, freeFromDaysAhead);
        return new DateFacts(date, state, daysAhead, notice, tooSoon, closed, inside, extraWeeks);
    }

    /**
     * What the calendar says about one slot on a date: the state of the date, or, on an allowed
     * date, {@link SlotState#PAST} once the slot has started and {@link SlotState#TOO_SOON} within
     * the lead time. {@link SlotState#AVAILABLE} means the calendar allows it; the counters decide
     * between available and full.
     */
    public SlotState slotState(DateFacts date, TimeSlot slot, Instant now) {
        if (date.state() != SlotState.AVAILABLE) {
            return date.state();
        }
        Instant start = slotStart(date.date(), slot);
        if (!start.isAfter(now)) {
            return SlotState.PAST;
        }
        if (Duration.between(now, start).compareTo(properties.sameDayLeadTime()) < 0) {
            return SlotState.TOO_SOON;
        }
        return SlotState.AVAILABLE;
    }

    /**
     * The calendar state of one slot, or empty if {@code slotId} is not in {@code
     * visits.timeSlots}.
     */
    public Optional<SlotState> slotState(
            VisitKind kind, LocalDate date, String slotId, LocalDate pickupDate, Instant now) {
        Optional<TimeSlot> slot = slot(slotId);
        if (slot.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(slotState(dateFacts(kind, date, pickupDate, now), slot.get(), now));
    }

    /** When the slot starts, as an instant. */
    public Instant slotStart(LocalDate date, TimeSlot slot) {
        return date.atTime(slot.start()).atZone(zone).toInstant();
    }

    private boolean noticeAllows(long daysAhead) {
        if (daysAhead == 0) {
            return sameDay;
        }
        return daysAhead >= freeFromDaysAhead || shortNotice;
    }

    private boolean isClosed(LocalDate date) {
        return properties.closedWeekdays().contains(date.getDayOfWeek())
                || properties.closedDates().contains(date);
    }
}
