package com.elitecloakroom.api.availability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import com.elitecloakroom.api.availability.SlotNotBookableException.Refusal;
import com.elitecloakroom.api.availability.SlotReservations.Outcome;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.Visit;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitSlotCounter;
import com.elitecloakroom.api.booking.VisitSlotCounterRepository;
import com.elitecloakroom.api.booking.VisitStatus;
import com.elitecloakroom.api.database.TestDatabase;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reserving, releasing and moving places, against a real PostgreSQL. The clock says 1 January 2027,
 * 15:30 in India, so 3 January is the first date; the capacity is 10.
 */
// The same properties as SlotAvailabilityTest, so both share one application context.
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(TestClockConfiguration.class)
class SlotReservationsTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 5);
    private static final SlotRef MORNING = new SlotRef(VisitKind.PICKUP, DAY, "morning");
    private static final SlotRef EVENING = new SlotRef(VisitKind.PICKUP, DAY, "evening");
    private static final SlotRef NEXT_DAY =
            new SlotRef(VisitKind.PICKUP, DAY.plusDays(1), "midday");

    @Autowired private SlotReservations reservations;
    @Autowired private VisitSlotCounterRepository counters;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
    }

    @Test
    void reservesUpToTheCapacityThenSaysFull() {
        for (int i = 0; i < 10; i++) {
            assertThat(reservations.reserve(MORNING, null)).isEqualTo(Outcome.RESERVED);
        }
        assertThat(reservations.reserve(MORNING, null)).isEqualTo(Outcome.FULL);
        assertThat(reserved(MORNING)).isEqualTo(10);
        // Another slot, and returns on the same slot, are counted apart.
        assertThat(reservations.reserve(EVENING, null)).isEqualTo(Outcome.RESERVED);
        SlotRef returnSlot = new SlotRef(VisitKind.RETURN, DAY, "morning");
        assertThat(reservations.reserve(returnSlot, DAY.minusDays(1))).isEqualTo(Outcome.RESERVED);
        assertThat(reserved(returnSlot)).isEqualTo(1);
    }

    @Test
    void checksTheCalendarBeforeReservingAnything() {
        LocalDate today = LocalDate.of(2027, 1, 1);
        assertRefused(
                new SlotRef(VisitKind.PICKUP, today.plusDays(1), "morning"),
                null,
                Refusal.TOO_SOON);
        assertRefused(
                new SlotRef(VisitKind.PICKUP, today.minusDays(1), "morning"), null, Refusal.PAST);
        assertRefused(
                new SlotRef(VisitKind.PICKUP, today.plusDays(91), "morning"),
                null,
                Refusal.OUTSIDE_WINDOW);
        assertRefused(new SlotRef(VisitKind.PICKUP, DAY, "night"), null, Refusal.UNKNOWN_SLOT);
        // A return on the pick-up day, or after the longest storage.
        assertRefused(new SlotRef(VisitKind.RETURN, DAY, "morning"), DAY, Refusal.OUTSIDE_WINDOW);
        assertRefused(
                new SlotRef(VisitKind.RETURN, DAY.plusDays(60 + 16 * 7), "morning"),
                DAY,
                Refusal.OUTSIDE_WINDOW);
        assertThat(count()).isZero();

        assertThatThrownBy(
                        () ->
                                reservations.reserve(
                                        new SlotRef(VisitKind.RETURN, DAY, "morning"), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void releasesAndNeverGoesBelowZero() {
        reservations.reserve(MORNING, null);
        assertThat(reservations.release(MORNING)).isTrue();
        assertThat(reserved(MORNING)).isZero();
        assertThat(reservations.release(MORNING)).isFalse();
        // A slot without a counter, or one in the past, can always be released.
        assertThat(reservations.release(EVENING)).isFalse();
        assertThat(
                        reservations.release(
                                new SlotRef(VisitKind.PICKUP, DAY.minusYears(1), "morning")))
                .isFalse();
    }

    @Test
    void movesToTheNewPlaceFirstAndKeepsTheOldOneWhenTheNewIsFull() {
        reservations.reserve(MORNING, null);
        fill(NEXT_DAY, 10);

        assertThat(reservations.move(MORNING, NEXT_DAY, null)).isEqualTo(Outcome.FULL);
        assertThat(reserved(MORNING)).isEqualTo(1);
        assertThat(reserved(NEXT_DAY)).isEqualTo(10);

        assertThat(reservations.move(MORNING, EVENING, null)).isEqualTo(Outcome.RESERVED);
        assertThat(reserved(MORNING)).isZero();
        assertThat(reserved(EVENING)).isEqualTo(1);

        assertThat(reservations.move(EVENING, EVENING, null)).isEqualTo(Outcome.UNCHANGED);
        assertThat(reserved(EVENING)).isEqualTo(1);

        // A move to a date the calendar refuses changes nothing.
        SlotRef tooSoon = new SlotRef(VisitKind.PICKUP, LocalDate.of(2027, 1, 2), "morning");
        assertThatThrownBy(() -> reservations.move(EVENING, tooSoon, null))
                .isInstanceOf(SlotNotBookableException.class);
        assertThat(reserved(EVENING)).isEqualTo(1);

        assertThatThrownBy(
                        () ->
                                reservations.move(
                                        EVENING,
                                        new SlotRef(VisitKind.RETURN, DAY, "morning"),
                                        DAY.minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMoveIsOneTransaction() {
        reservations.reserve(MORNING, null);
        assertThatThrownBy(
                        () ->
                                transactions.executeWithoutResult(
                                        status -> {
                                            assertThat(reservations.move(MORNING, EVENING, null))
                                                    .isEqualTo(Outcome.RESERVED);
                                            throw new IllegalStateException("the booking failed");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        // Both changes were rolled back with the caller's transaction.
        assertThat(reserved(MORNING)).isEqualTo(1);
        assertThat(reserved(EVENING)).isZero();
    }

    @Test
    void syncIsIdempotentForRetries() {
        assertThat(reservations.sync(null, MORNING, null)).isEqualTo(Outcome.RESERVED);
        // The same request again: the booking already holds MORNING.
        assertThat(reservations.sync(MORNING, MORNING, null)).isEqualTo(Outcome.UNCHANGED);
        assertThat(reserved(MORNING)).isEqualTo(1);

        assertThat(reservations.sync(MORNING, EVENING, null)).isEqualTo(Outcome.RESERVED);
        assertThat(reservations.sync(EVENING, EVENING, null)).isEqualTo(Outcome.UNCHANGED);
        assertThat(reserved(MORNING)).isZero();
        assertThat(reserved(EVENING)).isEqualTo(1);

        assertThat(reservations.sync(EVENING, null, null)).isEqualTo(Outcome.RELEASED);
        assertThat(reservations.sync(null, null, null)).isEqualTo(Outcome.UNCHANGED);
        assertThat(reserved(EVENING)).isZero();

        // An already-held place stays held even when it could no longer be booked now.
        clock.set(Instant.parse("2027-01-04T10:00:00Z"));
        assertThat(reservations.sync(MORNING, MORNING, null)).isEqualTo(Outcome.UNCHANGED);
    }

    @Test
    void aFailedBookingGivesItsPlaceBack() {
        assertThatThrownBy(
                        () ->
                                transactions.executeWithoutResult(
                                        status -> {
                                            reservations.sync(null, MORNING, null);
                                            throw new IllegalStateException("version conflict");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count()).isZero();
    }

    @Test
    void aVisitHoldsItsPlaceOnlyWhileTheBookingAwaitsPaymentOrIsServed() {
        Visit visit = visit(VisitKind.PICKUP);
        for (BookingStatus status : BookingStatus.values()) {
            boolean holds =
                    switch (status) {
                        case AWAITING_PAYMENT, CONFIRMED, PICKED_UP, IN_STORAGE, OUT_FOR_DELIVERY ->
                                true;
                        case DRAFT, DELIVERED, CANCELLED, EXPIRED -> false;
                    };
            assertThat(SlotReservations.heldBy(status, visit).isPresent())
                    .as(status.name())
                    .isEqualTo(holds);
        }
        assertThat(SlotReservations.heldBy(BookingStatus.CONFIRMED, visit)).contains(MORNING);
        assertThat(SlotReservations.heldBy(BookingStatus.CONFIRMED, null)).isEmpty();

        visit.changeStatus(VisitStatus.DONE, clock.instant());
        assertThat(SlotReservations.heldBy(BookingStatus.CONFIRMED, visit)).isEmpty();
    }

    @Test
    void twentyStudentsRacingForTheLastThreePlacesNeverOverfillTheSlot() throws Exception {
        fill(EVENING, 7);
        int students = 20;
        var start = new CountDownLatch(1);
        List<Future<Outcome>> tries = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(students)) {
            for (int i = 0; i < students; i++) {
                tries.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return reservations.reserve(EVENING, null);
                                }));
            }
            start.countDown();
            int reserved = 0;
            int full = 0;
            for (Future<Outcome> attempt : tries) {
                Outcome outcome = attempt.get();
                reserved += outcome == Outcome.RESERVED ? 1 : 0;
                full += outcome == Outcome.FULL ? 1 : 0;
            }
            assertThat(reserved).isEqualTo(3);
            assertThat(full).isEqualTo(17);
        }
        assertThat(reserved(EVENING)).isEqualTo(10);
    }

    @Test
    void racingMovesNeverOverfillTheTarget() throws Exception {
        fill(NEXT_DAY, 8);
        int students = 20;
        fill(MORNING, 10);
        fill(EVENING, 10);
        var start = new CountDownLatch(1);
        List<Future<Outcome>> tries = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(students)) {
            for (int i = 0; i < students; i++) {
                SlotRef from = i % 2 == 0 ? MORNING : EVENING;
                tries.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return reservations.move(from, NEXT_DAY, null);
                                }));
            }
            start.countDown();
            int moved = 0;
            for (Future<Outcome> attempt : tries) {
                moved += attempt.get() == Outcome.RESERVED ? 1 : 0;
            }
            assertThat(moved).isEqualTo(2);
        }
        assertThat(reserved(NEXT_DAY)).isEqualTo(10);
        assertThat(reserved(MORNING) + reserved(EVENING)).isEqualTo(18);
    }

    private void assertRefused(SlotRef slot, LocalDate pickupDate, Refusal refusal) {
        assertThatThrownBy(() -> reservations.reserve(slot, pickupDate))
                .isInstanceOfSatisfying(
                        SlotNotBookableException.class,
                        refused -> assertThat(refused.refusal()).isEqualTo(refusal));
    }

    private void fill(SlotRef slot, int places) {
        for (int i = 0; i < places; i++) {
            assertThat(
                            counters.reserve(
                                    slot.kind(), slot.date(), slot.slotId(), 10, clock.instant()))
                    .isTrue();
        }
    }

    private int reserved(SlotRef slot) {
        return counters.findById(new VisitSlotCounter.Key(slot.kind(), slot.date(), slot.slotId()))
                .map(VisitSlotCounter::getReserved)
                .orElse(0);
    }

    private long count() {
        return jdbc.sql("select coalesce(sum(reserved), 0) from visit_slot_counters")
                .query(Long.class)
                .single();
    }

    private Visit visit(VisitKind kind) {
        return Visit.atAddress(
                UUID.randomUUID(),
                kind,
                DAY,
                "morning",
                AddressKind.HOSTEL,
                "lpu",
                hostel(),
                clock.instant());
    }

    private static AddressLines hostel() {
        return AddressLines.hostel("BH-4", "512", null);
    }
}
