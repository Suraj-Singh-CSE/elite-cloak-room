package com.elitecloakroom.api.availability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.availability.VisitCalendar.DateFacts;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.settings.BusinessSettings;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The rules of {@link VisitCalendar}, without a database. settings.json has: free from 2 days
 * ahead, no short-notice price, same day off, 60 included days, at most 16 extra weeks, and the
 * slots 09–11, 11–13, 14–16 and 16–18.
 */
class VisitCalendarTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final BusinessSettings REAL = CalendarSettings.real();
    private static final LocalDate TODAY = LocalDate.of(2027, 5, 10);

    /** 10:30 in India on 10 May 2027, a Monday. */
    private static final Instant MORNING = india("2027-05-10T10:30");

    private final VisitCalendar calendar = new VisitCalendar(REAL, CalendarSettings.properties());

    private static Instant india(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(INDIA).toInstant();
    }

    private static DateFacts pickup(VisitCalendar calendar, LocalDate date, Instant now) {
        return calendar.dateFacts(VisitKind.PICKUP, date, null, now);
    }

    private static SlotState slot(
            VisitCalendar calendar, LocalDate date, String slotId, Instant now) {
        return calendar.slotState(VisitKind.PICKUP, date, slotId, null, now).orElseThrow();
    }

    @Test
    void theDayChangesAtMidnightInIndiaNotInUtc() {
        // 23:59:59 in India is 18:29:59 UTC: still 9 May in India, 9 May in UTC too.
        assertThat(calendar.today(Instant.parse("2027-05-09T18:29:59Z")))
                .isEqualTo(LocalDate.of(2027, 5, 9));
        // One second later it is 10 May in India while UTC still says 9 May.
        Instant justAfterMidnight = Instant.parse("2027-05-09T18:30:00Z");
        assertThat(calendar.today(justAfterMidnight)).isEqualTo(TODAY);
        assertThat(pickup(calendar, TODAY, justAfterMidnight).daysAhead()).isZero();
        assertThat(pickup(calendar, LocalDate.of(2027, 5, 9), justAfterMidnight).state())
                .isEqualTo(SlotState.PAST);
        // "2 days ahead" is counted from the Indian date: 12 May, not 11 May.
        assertThat(calendar.firstBookableDate(justAfterMidnight))
                .isEqualTo(LocalDate.of(2027, 5, 12));
        assertThat(calendar.firstBookableDate(Instant.parse("2027-05-09T18:29:59Z")))
                .isEqualTo(LocalDate.of(2027, 5, 11));
    }

    @Test
    void withTheSettingsOfTodayTheFirstPickUpIsTwoDaysAhead() {
        DateFacts today = pickup(calendar, TODAY, MORNING);
        assertThat(today.state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(today.tooSoon()).isTrue();
        assertThat(today.notice()).isEqualTo(NoticeKind.SAME_DAY);

        DateFacts tomorrow = pickup(calendar, TODAY.plusDays(1), MORNING);
        assertThat(tomorrow.state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(tomorrow.notice()).isEqualTo(NoticeKind.SHORT_NOTICE);

        DateFacts inTwoDays = pickup(calendar, TODAY.plusDays(2), MORNING);
        assertThat(inTwoDays.state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(inTwoDays.tooSoon()).isFalse();
        assertThat(inTwoDays.notice()).isEqualTo(NoticeKind.FREE);
        assertThat(inTwoDays.daysAhead()).isEqualTo(2);
        assertThat(inTwoDays.insideIncludedDays()).isNull();
        assertThat(inTwoDays.extraWeeks()).isNull();

        assertThat(calendar.pickupWindow(MORNING))
                .isEqualTo(new VisitCalendar.Window(TODAY.plusDays(2), TODAY.plusDays(90)));
        assertThat(slot(calendar, TODAY.plusDays(1), "evening", MORNING))
                .isEqualTo(SlotState.TOO_SOON);
        assertThat(slot(calendar, TODAY.plusDays(2), "morning", MORNING))
                .isEqualTo(SlotState.AVAILABLE);
    }

    @Test
    void aShortNoticePriceOpensTheDaysBeforeTheFreeOnes() {
        VisitCalendar shortNotice =
                new VisitCalendar(
                        CalendarSettings.withShortNotice(REAL, 4900L),
                        CalendarSettings.properties());

        assertThat(pickup(shortNotice, TODAY.plusDays(1), MORNING).state())
                .isEqualTo(SlotState.AVAILABLE);
        // Same day is still off.
        assertThat(pickup(shortNotice, TODAY, MORNING).state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(shortNotice.firstBookableDate(MORNING)).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void sameDayOpensTodayButNotTheShortNoticeDaysWithoutTheirPrice() {
        VisitCalendar sameDay =
                new VisitCalendar(
                        CalendarSettings.withSameDay(REAL, true), CalendarSettings.properties());

        DateFacts today = pickup(sameDay, TODAY, MORNING);
        assertThat(today.state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(today.notice()).isEqualTo(NoticeKind.SAME_DAY);
        assertThat(sameDay.firstBookableDate(MORNING)).isEqualTo(TODAY);
        // Tomorrow has no confirmed price (shortNoticePaise is null): not offered.
        assertThat(pickup(sameDay, TODAY.plusDays(1), MORNING).state())
                .isEqualTo(SlotState.TOO_SOON);
    }

    @Test
    void aSlotTodayNeedsTwoHoursOfLeadTime() {
        VisitCalendar sameDay =
                new VisitCalendar(
                        CalendarSettings.withSameDay(REAL, true), CalendarSettings.properties());

        // 10:30: 09–11 has started, 11–13 starts in 30 minutes, 14–16 in 3.5 hours.
        assertThat(slot(sameDay, TODAY, "morning", MORNING)).isEqualTo(SlotState.PAST);
        assertThat(slot(sameDay, TODAY, "midday", MORNING)).isEqualTo(SlotState.TOO_SOON);
        assertThat(slot(sameDay, TODAY, "afternoon", MORNING)).isEqualTo(SlotState.AVAILABLE);

        // Exactly 2 hours before 14:00 is still allowed; one second later it is not.
        assertThat(slot(sameDay, TODAY, "afternoon", india("2027-05-10T12:00")))
                .isEqualTo(SlotState.AVAILABLE);
        assertThat(slot(sameDay, TODAY, "afternoon", india("2027-05-10T12:00:01")))
                .isEqualTo(SlotState.TOO_SOON);
        // At 14:00 the slot has started.
        assertThat(slot(sameDay, TODAY, "afternoon", india("2027-05-10T14:00")))
                .isEqualTo(SlotState.PAST);
        assertThat(sameDay.slotStart(TODAY, sameDay.slot("afternoon").orElseThrow()))
                .isEqualTo(Instant.parse("2027-05-10T08:30:00Z"));
    }

    @Test
    void theLeadTimeReachesOverMidnight() {
        VisitCalendar longLead =
                new VisitCalendar(
                        CalendarSettings.withShortNotice(REAL, 4900L),
                        CalendarSettings.leadTime(Duration.ofHours(10)));
        Instant lateEvening = india("2027-05-10T23:30");

        assertThat(slot(longLead, TODAY.plusDays(1), "morning", lateEvening))
                .isEqualTo(SlotState.TOO_SOON);
        assertThat(slot(longLead, TODAY.plusDays(1), "midday", lateEvening))
                .isEqualTo(SlotState.AVAILABLE);
    }

    @Test
    void pickUpsGoUpToTheHorizon() {
        assertThat(pickup(calendar, TODAY.plusDays(90), MORNING).state())
                .isEqualTo(SlotState.AVAILABLE);
        assertThat(pickup(calendar, TODAY.plusDays(91), MORNING).state())
                .isEqualTo(SlotState.OUTSIDE_WINDOW);
        assertThat(slot(calendar, TODAY.plusDays(91), "morning", MORNING))
                .isEqualTo(SlotState.OUTSIDE_WINDOW);
    }

    @Test
    void pastDatesArePastWhateverElseApplies() {
        LocalDate yesterday = TODAY.minusDays(1);
        VisitCalendar closedYesterday =
                new VisitCalendar(REAL, CalendarSettings.closed(List.of(yesterday), Set.of()));

        DateFacts facts = pickup(closedYesterday, yesterday, MORNING);
        assertThat(facts.state()).isEqualTo(SlotState.PAST);
        assertThat(facts.daysAhead()).isEqualTo(-1);
        assertThat(facts.notice()).isNull();
        assertThat(facts.tooSoon()).isFalse();
        assertThat(facts.closed()).isTrue();
    }

    @Test
    void closedDatesAndWeekdaysHaveNoVisits() {
        LocalDate holiday = LocalDate.of(2027, 5, 20);
        VisitCalendar closed =
                new VisitCalendar(
                        REAL, CalendarSettings.closed(List.of(holiday), Set.of(DayOfWeek.SUNDAY)));

        DateFacts facts = pickup(closed, holiday, MORNING);
        assertThat(facts.state()).isEqualTo(SlotState.CLOSED);
        assertThat(facts.closed()).isTrue();
        assertThat(slot(closed, holiday, "morning", MORNING)).isEqualTo(SlotState.CLOSED);

        LocalDate sunday = LocalDate.of(2027, 5, 16);
        assertThat(pickup(closed, sunday, MORNING).state()).isEqualTo(SlotState.CLOSED);
        assertThat(pickup(closed, sunday.plusDays(1), MORNING).state())
                .isEqualTo(SlotState.AVAILABLE);
        // Returns too.
        assertThat(
                        closed.dateFacts(
                                        VisitKind.RETURN,
                                        LocalDate.of(2027, 7, 11),
                                        LocalDate.of(2027, 5, 15),
                                        MORNING)
                                .state())
                .isEqualTo(SlotState.CLOSED);
        // Too soon and closed: closed wins, and both facts are there.
        DateFacts tomorrowClosed =
                pickup(
                        new VisitCalendar(
                                REAL,
                                CalendarSettings.closed(List.of(TODAY.plusDays(1)), Set.of())),
                        TODAY.plusDays(1),
                        MORNING);
        assertThat(tomorrowClosed.state()).isEqualTo(SlotState.CLOSED);
        assertThat(tomorrowClosed.tooSoon()).isTrue();
    }

    @Test
    void theReturnWindowRunsFromTheNextDayToTheEndOfTheLongestStorage() {
        LocalDate pickup = LocalDate.of(2027, 5, 15);
        VisitCalendar.ReturnWindow window = calendar.returnWindow(pickup);

        // C4: "60 days included, 15 May – 13 Jul 2027".
        assertThat(window.first()).isEqualTo(LocalDate.of(2027, 5, 16));
        assertThat(window.includedUntil()).isEqualTo(LocalDate.of(2027, 7, 13));
        assertThat(window.last()).isEqualTo(LocalDate.of(2027, 7, 13).plusWeeks(16));

        assertThat(returnFacts(pickup, pickup).state()).isEqualTo(SlotState.OUTSIDE_WINDOW);
        DateFacts first = returnFacts(pickup, window.first());
        assertThat(first.state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(first.insideIncludedDays()).isTrue();
        assertThat(first.extraWeeks()).isZero();

        DateFacts lastIncluded = returnFacts(pickup, window.includedUntil());
        assertThat(lastIncluded.insideIncludedDays()).isTrue();
        assertThat(lastIncluded.extraWeeks()).isZero();

        DateFacts firstExtra = returnFacts(pickup, window.includedUntil().plusDays(1));
        assertThat(firstExtra.insideIncludedDays()).isFalse();
        assertThat(firstExtra.extraWeeks()).isEqualTo(1);

        DateFacts last = returnFacts(pickup, window.last());
        assertThat(last.state()).isEqualTo(SlotState.AVAILABLE);
        assertThat(last.extraWeeks()).isEqualTo(16);

        DateFacts beyond = returnFacts(pickup, window.last().plusDays(1));
        assertThat(beyond.state()).isEqualTo(SlotState.OUTSIDE_WINDOW);
        assertThat(beyond.insideIncludedDays()).isNull();
        assertThat(beyond.extraWeeks()).isNull();

        assertThatThrownBy(
                        () -> calendar.dateFacts(VisitKind.RETURN, window.first(), null, MORNING))
                .isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "2027-05-16, 0",
        "2027-07-13, 0",
        "2027-07-14, 1",
        "2027-07-20, 1",
        "2027-07-21, 2",
        "2027-07-27, 2",
        "2027-07-28, 3",
        "2027-11-02, 16",
        "2027-11-03, 17"
    })
    void extraWeeksAreTheDaysAfterTheIncludedOnesRoundedUpToWholeWeeks(
            LocalDate returnDate, int weeks) {
        assertThat(calendar.extraWeeksFor(LocalDate.of(2027, 5, 15), returnDate)).isEqualTo(weeks);
    }

    @Test
    void extraWeeksNeedAReturnAfterThePickUp() {
        LocalDate pickup = LocalDate.of(2027, 5, 15);
        assertThatThrownBy(() -> calendar.extraWeeksFor(pickup, pickup))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calendar.extraWeeksFor(pickup, pickup.minusDays(3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void otherStorageSettingsMoveTheWindow() {
        VisitCalendar short7 =
                new VisitCalendar(
                        CalendarSettings.withStorage(REAL, 7, 0), CalendarSettings.properties());
        VisitCalendar.ReturnWindow window = short7.returnWindow(LocalDate.of(2027, 5, 15));
        assertThat(window.includedUntil()).isEqualTo(LocalDate.of(2027, 5, 21));
        assertThat(window.last()).isEqualTo(window.includedUntil());
    }

    @Test
    void aReturnFollowsTheNoticeRulesFromToday() {
        // Picked up yesterday: the return window starts today, but the notice rules still apply.
        LocalDate pickup = TODAY.minusDays(1);
        assertThat(returnFacts(pickup, TODAY).state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(returnFacts(pickup, TODAY.plusDays(1)).state()).isEqualTo(SlotState.TOO_SOON);
        assertThat(returnFacts(pickup, TODAY.plusDays(2)).state()).isEqualTo(SlotState.AVAILABLE);
        // A pick-up long ago: returns before today are past, not outside the window.
        assertThat(returnFacts(TODAY.minusDays(30), TODAY.minusDays(1)).state())
                .isEqualTo(SlotState.PAST);
    }

    @Test
    void anUnknownSlotHasNoState() {
        assertThat(calendar.slotState(VisitKind.PICKUP, TODAY.plusDays(5), "night", null, MORNING))
                .isEmpty();
        assertThat(calendar.timeSlots())
                .extracting(BusinessSettings.TimeSlot::id)
                .containsExactly("morning", "midday", "afternoon", "evening");
    }

    private DateFacts returnFacts(LocalDate pickup, LocalDate date) {
        return calendar.dateFacts(VisitKind.RETURN, date, pickup, MORNING);
    }
}
