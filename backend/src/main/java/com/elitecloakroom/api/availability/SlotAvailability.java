package com.elitecloakroom.api.availability;

import com.elitecloakroom.api.availability.VisitCalendar.DateFacts;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitSlotCounter;
import com.elitecloakroom.api.booking.VisitSlotCounterRepository;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.TimeSlot;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The places left in every time slot of a range of dates: the calendar ({@link VisitCalendar}) and
 * the counters of {@code visit_slot_counters}, read in one query for the whole range. The numbers
 * here are exact and stay on the server; the address of the website shows them only as levels
 * ({@link AvailabilityController}).
 */
@Service
public class SlotAvailability {

    /** The longest range of one query, in days, both ends included: two months. */
    public static final int MAX_DAYS = 62;

    private final VisitCalendar calendar;
    private final VisitSlotCounterRepository counters;
    private final int capacity;
    private final Clock clock;

    SlotAvailability(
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
     * One time slot on one date.
     *
     * @param capacity {@code visits.slotCapacity}
     * @param reserved places taken, from the counter (0 without one)
     * @param remaining places left, never below 0 (the capacity may have been lowered)
     */
    public record Slot(
            String slotId,
            LocalTime start,
            LocalTime end,
            int capacity,
            int reserved,
            int remaining,
            SlotState state) {}

    /**
     * One date with its slots.
     *
     * @param state the state of the date: that of the calendar if it refuses the date; otherwise
     *     {@link SlotState#AVAILABLE} if a slot is, else {@link SlotState#FULL} if a slot is full,
     *     else the state of the slots (all past or too soon, such as late in the evening of today)
     */
    public record Day(DateFacts facts, SlotState state, List<Slot> slots) {

        public LocalDate date() {
            return facts.date();
        }
    }

    /**
     * Every date from {@code from} to {@code to}, both included, with every slot.
     *
     * @param pickupDate required for {@link VisitKind#RETURN}, ignored for a pick-up
     * @throws IllegalArgumentException if {@code to} is before {@code from} or the range is longer
     *     than {@value #MAX_DAYS} days
     */
    @Transactional(readOnly = true)
    public List<Day> between(VisitKind kind, LocalDate from, LocalDate to, LocalDate pickupDate) {
        Objects.requireNonNull(kind, "kind");
        checkRange(from, to);
        if (kind == VisitKind.RETURN) {
            Objects.requireNonNull(pickupDate, "A return needs the pick-up date");
        }
        Instant now = clock.instant();
        Map<VisitSlotCounter.Key, Integer> reserved = new HashMap<>();
        for (VisitSlotCounter counter : counters.findByKindBetween(kind, from, to)) {
            reserved.put(counter.getKey(), counter.getReserved());
        }

        List<Day> days = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            DateFacts facts = calendar.dateFacts(kind, date, pickupDate, now);
            List<Slot> slots = new ArrayList<>();
            for (TimeSlot slot : calendar.timeSlots()) {
                int taken =
                        reserved.getOrDefault(new VisitSlotCounter.Key(kind, date, slot.id()), 0);
                int remaining = Math.max(0, capacity - taken);
                SlotState state = calendar.slotState(facts, slot, now);
                if (state == SlotState.AVAILABLE && remaining == 0) {
                    state = SlotState.FULL;
                }
                slots.add(
                        new Slot(
                                slot.id(),
                                slot.start(),
                                slot.end(),
                                capacity,
                                taken,
                                remaining,
                                state));
            }
            days.add(new Day(facts, dayState(facts, slots), List.copyOf(slots)));
        }
        return List.copyOf(days);
    }

    static void checkRange(LocalDate from, LocalDate to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("The range ends before it starts");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("The range is longer than " + MAX_DAYS + " days");
        }
    }

    private static SlotState dayState(DateFacts facts, List<Slot> slots) {
        if (facts.state() != SlotState.AVAILABLE) {
            return facts.state();
        }
        for (SlotState candidate :
                List.of(SlotState.AVAILABLE, SlotState.FULL, SlotState.TOO_SOON)) {
            if (slots.stream().anyMatch(slot -> slot.state() == candidate)) {
                return candidate;
            }
        }
        return SlotState.PAST;
    }
}
