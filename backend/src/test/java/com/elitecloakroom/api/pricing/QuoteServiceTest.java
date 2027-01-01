package com.elitecloakroom.api.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingItem;
import com.elitecloakroom.api.booking.BookingItemRepository;
import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingPriceLine;
import com.elitecloakroom.api.booking.BookingPriceLineRepository;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.BookingTransitionException;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.booking.StatusActor;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.settings.TestSettings;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** {@link QuoteService} against a real PostgreSQL, with the checks of the tables. */
@SpringBootTest
@Import(TestClockConfiguration.class)
class QuoteServiceTest {

    /** 2027-01-01 in Asia/Kolkata; the pick-up is free and without early bird. */
    private static final LocalDate PICK_UP = LocalDate.parse("2027-01-06");

    @Autowired private QuoteService quotes;
    @Autowired private BookingRepository bookings;
    @Autowired private BookingItemRepository items;
    @Autowired private BookingPriceLineRepository lines;
    @Autowired private UserAccountRepository users;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @MockitoSpyBean private AuditLog auditLog;

    private UserAccount asha;
    private Booking booking;

    @BeforeEach
    void createDraft() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
        asha = BookingRows.user(users, clock.instant());
        booking = bookings.save(BookingRows.draft(asha, clock.instant()));
        clock.advance(Duration.ofMinutes(1));
    }

    private Booking reload() {
        return bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
    }

    @Test
    void storesThePriceOfADraft() {
        Quote quote = quotes.quote(asha.getId(), booking, Map.of("cycle", 1), PICK_UP);

        assertThat(quote.totalPaise()).isEqualTo(85_800);
        Booking stored = reload();
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(stored.getSubtotalPaise()).isEqualTo(85_800);
        assertThat(stored.getDiscountPaise()).isZero();
        assertThat(stored.getTotalPaise()).isEqualTo(85_800);
        assertThat(stored.getSettingsVersion())
                .isEqualTo(SettingsVersion.of(TestSettings.fileBytes()))
                .isEqualTo(quote.settingsVersion());
        assertThat(stored.getQuoteExpiresAt())
                .isEqualTo(clock.instant().plus(Duration.ofMinutes(30)));

        assertThat(lines.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .extracting(
                        BookingPriceLine::getPosition,
                        BookingPriceLine::getKind,
                        BookingPriceLine::getLabel,
                        BookingPriceLine::getAmountPaise)
                .containsExactly(
                        tuple(0, PriceLineKind.PLAN, "Basic Plan · 60 days", 55_900L),
                        tuple(1, PriceLineKind.ADD_ON, "Cycle × 1", 29_900L),
                        tuple(2, PriceLineKind.VISITS, "Pick-up & drop-off · Free", 0L));
        assertThat(items.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .extracting(
                        BookingItem::getItemId,
                        BookingItem::getSource,
                        BookingItem::getQuantity,
                        BookingItem::getUnitPricePaise)
                .containsExactly(
                        tuple("bucket", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("mattress", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("medium-box", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("pillow", BookingItemSource.PLAN_INCLUDED, 2, 0L),
                        tuple("trolley-bag", BookingItemSource.PLAN_INCLUDED, 1, 0L),
                        tuple("cycle", BookingItemSource.ADD_ON, 1, 29_900L));

        // The database agrees: the lines add up to the total it stores.
        assertThat(
                        jdbc.sql(
                                        "select sum(l.amount_paise) = b.total_paise from booking_price_lines l"
                                                + " join bookings b on b.id = l.booking_id"
                                                + " where b.id = :id group by b.total_paise")
                                .param("id", booking.getId())
                                .query(Boolean.class)
                                .single())
                .isTrue();
    }

    @Test
    void writesOneAuditEventWithIdsAndTheTotalOnly() {
        quotes.quote(asha.getId(), booking, Map.of(), PICK_UP);

        List<Map<String, Object>> events =
                jdbc.sql("select type, user_id, detail::text as detail from audit_events")
                        .query()
                        .listOfRows();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst())
                .containsEntry("type", AuditEventType.BOOKING_QUOTED.name())
                .containsEntry("user_id", asha.getId());
        assertThat((String) events.getFirst().get("detail"))
                .isEqualTo("{\"bookingId\": \"" + booking.getId() + "\", \"totalPaise\": 55900}");
    }

    @Test
    void pricingAgainReplacesTheLinesAndItems() {
        quotes.quote(asha.getId(), booking, Map.of("cycle", 2, "cooler", 1), PICK_UP);
        List<UUID> firstLines =
                lines.findForSystemByBookingId(booking.getId()).stream()
                        .map(BookingPriceLine::getId)
                        .toList();

        clock.advance(Duration.ofMinutes(5));
        Quote again = quotes.quote(asha.getId(), reload(), Map.of(), PICK_UP);

        assertThat(again.totalPaise()).isEqualTo(55_900);
        assertThat(lines.findForSystemByBookingId(booking.getId()))
                .extracting(BookingPriceLine::getKind)
                .containsExactly(PriceLineKind.PLAN, PriceLineKind.VISITS);
        assertThat(lines.findForSystemByBookingId(booking.getId()))
                .extracting(BookingPriceLine::getId)
                .doesNotContainAnyElementsOf(firstLines);
        assertThat(items.findForSystemByBookingId(booking.getId()))
                .extracting(BookingItem::getSource)
                .containsOnly(BookingItemSource.PLAN_INCLUDED);
        assertThat(reload().getTotalPaise()).isEqualTo(55_900);
        assertThat(reload().getQuoteExpiresAt())
                .isEqualTo(clock.instant().plus(Duration.ofMinutes(30)));
    }

    @Test
    void aBookingWaitingForPaymentIsPricedAgainAsADraft() {
        Booking waiting = bookings.save(BookingRows.awaitingPayment(asha, clock.instant()));
        clock.advance(Duration.ofMinutes(1));

        quotes.quote(asha.getId(), waiting, Map.of("cooler", 1), PICK_UP);

        Booking stored = bookings.findByIdAndUserId(waiting.getId(), asha.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(stored.getTotalPaise()).isEqualTo(85_800);
        assertThat(stored.getSettingsVersion()).isNotEqualTo(BookingRows.SETTINGS_VERSION);
    }

    @Test
    void refusesAConfirmedBookingAndChangesNothing() {
        Booking paid = BookingRows.awaitingPayment(asha, clock.instant());
        paid.moveTo(BookingStatus.CONFIRMED, StatusActor.SYSTEM, clock.instant());
        Booking saved = bookings.save(paid);

        assertThatExceptionOfType(BookingTransitionException.class)
                .isThrownBy(() -> quotes.quote(asha.getId(), saved, Map.of(), PICK_UP));
        assertThat(bookings.findByIdAndUserId(saved.getId(), asha.getId()).orElseThrow())
                .extracting(Booking::getStatus, Booking::getTotalPaise)
                .containsExactly(BookingStatus.CONFIRMED, 85_800L);
        assertThat(lines.findForSystemByBookingId(saved.getId())).isEmpty();
    }

    @Test
    void refusesTheBookingOfAnotherStudent() {
        UserAccount ravi = BookingRows.user(users, clock.instant());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> quotes.quote(ravi.getId(), booking, Map.of(), PICK_UP));
        assertThat(reload().hasQuote()).isFalse();
        assertThat(jdbc.sql("select count(*) from audit_events").query(Long.class).single())
                .isZero();
    }

    @Test
    void aRefusedChoiceKeepsThePreviousPrice() {
        quotes.quote(asha.getId(), booking, Map.of("cycle", 1), PICK_UP);

        assertThatExceptionOfType(PricingException.class)
                .isThrownBy(
                        () ->
                                quotes.quote(
                                        asha.getId(),
                                        reload(),
                                        Map.of("cycle", 1),
                                        LocalDate.parse("2026-12-31")))
                .extracting(PricingException::getFailure)
                .isEqualTo(PricingFailure.PICKUP_DATE_IN_PAST);
        assertThat(lines.findForSystemByBookingId(booking.getId())).hasSize(3);
        assertThat(reload().getTotalPaise()).isEqualTo(85_800);
    }

    @Test
    void aFailureAfterTheLinesWereWrittenUndoesEverything() {
        quotes.quote(asha.getId(), booking, Map.of("cycle", 1), PICK_UP);
        Booking before = reload();
        List<UUID> linesBefore =
                lines.findForSystemByBookingId(booking.getId()).stream()
                        .map(BookingPriceLine::getId)
                        .toList();
        doThrow(new IllegalStateException("audit down"))
                .when(auditLog)
                .record(eq(AuditEventType.BOOKING_QUOTED), any(), any(), any(), anyMap());
        clock.advance(Duration.ofMinutes(3));

        assertThatThrownBy(() -> quotes.quote(asha.getId(), before, Map.of("cooler", 3), PICK_UP))
                .hasMessage("audit down");

        Booking after = reload();
        assertThat(after.getTotalPaise()).isEqualTo(85_800);
        assertThat(after.getQuoteExpiresAt()).isEqualTo(before.getQuoteExpiresAt());
        assertThat(after.getVersion()).isEqualTo(before.getVersion());
        assertThat(lines.findForSystemByBookingId(booking.getId()))
                .extracting(BookingPriceLine::getId)
                .containsExactlyElementsOf(linesBefore);
        assertThat(items.findForSystemByBookingId(booking.getId()))
                .extracting(BookingItem::getItemId)
                .contains("cycle")
                .doesNotContain("cooler");
    }
}
