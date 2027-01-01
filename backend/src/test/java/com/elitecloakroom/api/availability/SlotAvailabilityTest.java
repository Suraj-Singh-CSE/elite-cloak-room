package com.elitecloakroom.api.availability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.availability.SlotAvailability.Day;
import com.elitecloakroom.api.availability.SlotAvailability.Slot;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitSlotCounterRepository;
import com.elitecloakroom.api.database.TestDatabase;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Places left per date and slot, against a real PostgreSQL. The clock says 1 January 2027, 15:30 in
 * India; the capacity is 10 (settings.json).
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(TestClockConfiguration.class)
class SlotAvailabilityTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    @Autowired private SlotAvailability availability;
    @Autowired private VisitSlotCounterRepository counters;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private BookingCalendarProperties properties;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
    }

    @Test
    void givesEveryDateAndSlotWithItsStateAndCount() {
        LocalDate busy = TODAY.plusDays(4);
        take(VisitKind.PICKUP, busy, "morning", 10);
        take(VisitKind.PICKUP, busy, "midday", 8);
        // Returns are counted apart and do not change pick-ups.
        take(VisitKind.RETURN, busy, "afternoon", 10);

        List<Day> days = availability.between(VisitKind.PICKUP, TODAY, TODAY.plusDays(9), null);

        assertThat(days).hasSize(10);
        assertThat(days).extracting(Day::date).startsWith(TODAY).endsWith(TODAY.plusDays(9));
        assertThat(days.get(0).state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(days.get(1).state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(days.get(2).state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(days.get(0).slots()).extracting(Slot::state).containsOnly(SlotState.TOO_SOON);

        Day day = days.get(4);
        assertThat(day.state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(day.slots())
                .extracting(Slot::slotId, Slot::reserved, Slot::remaining, Slot::state)
                .containsExactly(
                        tuple("morning", 10, 0, SlotState.FULL),
                        tuple("midday", 8, 2, SlotState.AVAILABLE),
                        tuple("afternoon", 0, 10, SlotState.AVAILABLE),
                        tuple("evening", 0, 10, SlotState.AVAILABLE));
        assertThat(day.slots()).extracting(Slot::capacity).containsOnly(10);
        assertThat(day.slots().get(0).start()).hasToString("09:00");
        assertThat(day.slots().get(0).end()).hasToString("11:00");
    }

    @Test
    void aDateWithEverySlotFullIsFull() {
        LocalDate full = TODAY.plusDays(5);
        for (String slot : List.of("morning", "midday", "afternoon", "evening")) {
            take(VisitKind.PICKUP, full, slot, 10);
        }
        Day day = availability.between(VisitKind.PICKUP, full, full, null).getFirst();
        assertThat(day.state()).isEqualTo(SlotState.FULL);
        assertThat(day.slots()).extracting(Slot::state).containsOnly(SlotState.FULL);
    }

    @Test
    void aCapacityLoweredBelowTheReservedCountLeavesNothing() {
        LocalDate date = TODAY.plusDays(6);
        take(VisitKind.PICKUP, date, "evening", 10);
        jdbc.sql("update visit_slot_counters set reserved = 12").update();

        Slot evening =
                availability.between(VisitKind.PICKUP, date, date, null).getFirst().slots().get(3);
        assertThat(evening.reserved()).isEqualTo(12);
        assertThat(evening.remaining()).isZero();
        assertThat(evening.state()).isEqualTo(SlotState.FULL);
    }

    @Test
    void aSlotThatCannotBeBookedKeepsItsReasonEvenWhenFull() {
        take(VisitKind.PICKUP, TODAY.plusDays(1), "morning", 10);
        Slot morning =
                availability
                        .between(VisitKind.PICKUP, TODAY.plusDays(1), TODAY.plusDays(1), null)
                        .getFirst()
                        .slots()
                        .getFirst();
        assertThat(morning.state()).isEqualTo(SlotState.TOO_SOON);
    }

    @Test
    void returnsUseThePickUpDate() {
        LocalDate pickup = TODAY.plusDays(10);
        List<Day> days =
                availability.between(VisitKind.RETURN, pickup, pickup.plusDays(61), pickup);

        assertThat(days.get(0).state()).isEqualTo(SlotState.OUTSIDE_WINDOW);
        assertThat(days.get(1).state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(days.get(1).facts().insideIncludedDays()).isTrue();
        assertThat(days.get(59).facts().extraWeeks()).isZero();
        assertThat(days.get(60).facts().extraWeeks()).isEqualTo(1);
        assertThat(days.get(60).facts().insideIncludedDays()).isFalse();
    }

    @Test
    void readsTheWholeRangeWithOneQuery() {
        take(VisitKind.PICKUP, TODAY.plusDays(3), "morning", 1);
        take(VisitKind.PICKUP, TODAY.plusDays(40), "evening", 1);
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        List<Day> days = availability.between(VisitKind.PICKUP, TODAY, TODAY.plusDays(61), null);

        assertThat(days).hasSize(SlotAvailability.MAX_DAYS);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        assertThat(days.get(3).slots().getFirst().reserved()).isEqualTo(1);
        assertThat(days.get(40).slots().get(3).reserved()).isEqualTo(1);
    }

    @Test
    void refusesARangeThatIsTooLongOrBackwards() {
        assertThatThrownBy(
                        () ->
                                availability.between(
                                        VisitKind.PICKUP, TODAY, TODAY.plusDays(62), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                availability.between(
                                        VisitKind.PICKUP, TODAY, TODAY.minusDays(1), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> availability.between(VisitKind.RETURN, TODAY, TODAY, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theDefaultsOfApplicationYaml() {
        assertThat(properties.pickupHorizonDays()).isEqualTo(90);
        assertThat(properties.sameDayLeadTime()).isEqualTo(Duration.ofHours(2));
        assertThat(properties.closedDates()).isEmpty();
        assertThat(properties.closedWeekdays()).isEmpty();
        assertThat(properties.fewLeftThreshold()).isEqualTo(3);
        assertThat(properties.availabilityPerUserPerMinute()).isEqualTo(120);
    }

    private void take(VisitKind kind, LocalDate date, String slotId, int places) {
        for (int i = 0; i < places; i++) {
            assertThat(counters.reserve(kind, date, slotId, 10, clock.instant())).isTrue();
        }
    }
}
