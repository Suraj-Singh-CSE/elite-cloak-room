package com.elitecloakroom.api.booking;

import static com.elitecloakroom.api.booking.BookingStatus.AWAITING_PAYMENT;
import static com.elitecloakroom.api.booking.BookingStatus.CANCELLED;
import static com.elitecloakroom.api.booking.BookingStatus.CONFIRMED;
import static com.elitecloakroom.api.booking.BookingStatus.DELIVERED;
import static com.elitecloakroom.api.booking.BookingStatus.DRAFT;
import static com.elitecloakroom.api.booking.BookingStatus.EXPIRED;
import static com.elitecloakroom.api.booking.BookingStatus.IN_STORAGE;
import static com.elitecloakroom.api.booking.BookingStatus.OUT_FOR_DELIVERY;
import static com.elitecloakroom.api.booking.BookingStatus.PICKED_UP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.user.UserAccount;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class BookingStatusTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    /** The table of the design. A change here must be a decision, not an accident. */
    private static final Map<BookingStatus, Set<BookingStatus>> EXPECTED =
            Map.of(
                    DRAFT, EnumSet.of(AWAITING_PAYMENT, CANCELLED, EXPIRED),
                    AWAITING_PAYMENT, EnumSet.of(CONFIRMED, DRAFT, CANCELLED, EXPIRED),
                    CONFIRMED, EnumSet.of(PICKED_UP, CANCELLED),
                    PICKED_UP, EnumSet.of(IN_STORAGE),
                    IN_STORAGE, EnumSet.of(OUT_FOR_DELIVERY),
                    OUT_FOR_DELIVERY, EnumSet.of(DELIVERED, IN_STORAGE),
                    DELIVERED, EnumSet.noneOf(BookingStatus.class),
                    CANCELLED, EnumSet.noneOf(BookingStatus.class),
                    EXPIRED, EnumSet.noneOf(BookingStatus.class));

    @Test
    void hasExactlyTheAllowedSteps() {
        assertThat(EXPECTED.keySet()).containsExactlyInAnyOrder(BookingStatus.values());
        for (BookingStatus from : BookingStatus.values()) {
            assertThat(from.next()).as("after " + from).isEqualTo(EXPECTED.get(from));
        }
    }

    @ParameterizedTest
    @EnumSource(BookingStatus.class)
    void allowsTheStepsOfTheTableAndRefusesEveryOther(BookingStatus from) {
        for (BookingStatus to : BookingStatus.values()) {
            if (EXPECTED.get(from).contains(to)) {
                assertThat(from.canMoveTo(to)).isTrue();
                from.checkMoveTo(to);
            } else {
                assertThat(from.canMoveTo(to)).as(from + " to " + to).isFalse();
                assertThatThrownBy(() -> from.checkMoveTo(to))
                        .isInstanceOf(BookingTransitionException.class)
                        .hasMessage("A booking cannot go from " + from + " to " + to)
                        .satisfies(
                                error -> {
                                    var refused = (BookingTransitionException) error;
                                    assertThat(refused.getFrom()).isEqualTo(from);
                                    assertThat(refused.getTo()).isEqualTo(to);
                                });
            }
        }
        assertThatThrownBy(() -> from.checkMoveTo(null))
                .isInstanceOf(BookingTransitionException.class);
    }

    @Test
    void neverGoesBackToAStatusBeforePayment() {
        for (BookingStatus paid : EnumSet.of(CONFIRMED, PICKED_UP, IN_STORAGE, OUT_FOR_DELIVERY)) {
            assertThat(paid.canMoveTo(DRAFT)).isFalse();
            assertThat(paid.canMoveTo(AWAITING_PAYMENT)).isFalse();
            assertThat(paid.canMoveTo(EXPIRED)).isFalse();
            assertThat(paid.isPaid()).isTrue();
        }
        assertThat(EnumSet.of(DELIVERED, CANCELLED, EXPIRED))
                .allSatisfy(status -> assertThat(status.isFinal()).isTrue());
        assertThat(DRAFT.isPaid()).isFalse();
        assertThat(AWAITING_PAYMENT.isPaid()).isFalse();
        // Only AWAITING_PAYMENT leads to CONFIRMED, the step of the signed webhook.
        assertThat(BookingStatus.values())
                .filteredOn(status -> status.canMoveTo(CONFIRMED))
                .containsExactly(AWAITING_PAYMENT);
    }

    @Test
    void aBookingFollowsTheTableFromDraftToDelivered() {
        Booking booking = BookingRows.draft(owner(), NOW);
        assertThat(booking.getStatus()).isEqualTo(DRAFT);

        booking.recordQuote(85_800, 8_580, BookingRows.SETTINGS_VERSION, NOW.plusSeconds(600), NOW);
        assertThat(booking.getTotalPaise()).isEqualTo(77_220);
        booking.moveTo(AWAITING_PAYMENT, StatusActor.SYSTEM, NOW);
        assertThat(booking.getConfirmedAt()).isNull();

        Instant paid = NOW.plusSeconds(60);
        booking.moveTo(CONFIRMED, StatusActor.SYSTEM, paid);
        assertThat(booking.getConfirmedAt()).isEqualTo(paid);
        booking.moveTo(PICKED_UP, StatusActor.SYSTEM, paid);
        booking.moveTo(IN_STORAGE, StatusActor.SYSTEM, paid);
        booking.moveTo(OUT_FOR_DELIVERY, StatusActor.SYSTEM, paid);
        booking.moveTo(IN_STORAGE, StatusActor.SYSTEM, paid);
        booking.moveTo(OUT_FOR_DELIVERY, StatusActor.SYSTEM, paid);
        booking.moveTo(DELIVERED, StatusActor.SYSTEM, paid);
        assertThat(booking.getStatus()).isEqualTo(DELIVERED);
        assertThat(booking.getUpdatedAt()).isEqualTo(paid);

        assertThatThrownBy(() -> booking.cancel("too late", StatusActor.SYSTEM, paid))
                .isInstanceOf(BookingTransitionException.class);
    }

    @Test
    void waitsForPaymentOnlyWithAPrice() {
        Booking booking = BookingRows.draft(owner(), NOW);
        assertThatThrownBy(() -> booking.moveTo(AWAITING_PAYMENT, StatusActor.SYSTEM, NOW))
                .isInstanceOf(BookingTransitionException.class)
                .hasMessageContaining("without a price");
        assertThat(booking.getStatus()).isEqualTo(DRAFT);
    }

    @Test
    void goingBackToDraftNeedsANewPrice() {
        Booking booking = BookingRows.awaitingPayment(owner(), NOW);
        assertThatThrownBy(() -> booking.changePacking(true, NOW))
                .isInstanceOf(BookingTransitionException.class)
                .hasMessage("A booking in AWAITING_PAYMENT cannot change its packing");
        assertThatThrownBy(
                        () ->
                                booking.recordQuote(
                                        1,
                                        0,
                                        BookingRows.SETTINGS_VERSION,
                                        NOW.plusSeconds(1),
                                        NOW))
                .isInstanceOf(BookingTransitionException.class);

        booking.moveTo(DRAFT, StatusActor.SYSTEM, NOW);
        assertThat(booking.getQuoteExpiresAt()).isNull();
        assertThat(booking.hasQuote()).isFalse();
        assertThatThrownBy(() -> booking.moveTo(AWAITING_PAYMENT, StatusActor.SYSTEM, NOW))
                .isInstanceOf(BookingTransitionException.class);
        booking.changePacking(true, NOW);
        assertThat(booking.hasPacking()).isTrue();
    }

    @Test
    void cancelsOnlyThroughCancel() {
        Booking booking = BookingRows.draft(owner(), NOW);
        assertThatThrownBy(() -> booking.moveTo(CANCELLED, StatusActor.SYSTEM, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        booking.cancel("Changed my mind", StatusActor.SYSTEM, NOW);
        assertThat(booking.getStatus()).isEqualTo(CANCELLED);
        assertThat(booking.getCancelledAt()).isEqualTo(NOW);
        assertThat(booking.getCancelReason()).isEqualTo("Changed my mind");
        assertThatThrownBy(() -> booking.moveTo(DRAFT, StatusActor.SYSTEM, NOW))
                .isInstanceOf(BookingTransitionException.class);
    }

    @Test
    void refusesAPriceThatIsNotConsistent() {
        Booking booking = BookingRows.draft(owner(), NOW);
        String version = BookingRows.SETTINGS_VERSION;
        Instant later = NOW.plusSeconds(60);
        assertThatThrownBy(() -> booking.recordQuote(-1, 0, version, later, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking.recordQuote(100, 101, version, later, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking.recordQuote(100, 0, "v1", later, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking.recordQuote(100, 0, version, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking.changeStorage(-1, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> booking.changeDraftStep(6, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesAReferenceOfAnotherFormat() {
        UUID owner = UUID.randomUUID();
        assertThatThrownBy(() -> new Booking("ECR-10245", owner, BookingPlan.BASIC, "lpu", 60, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void showsOnlyIdsAndTheStatus() {
        Booking booking = BookingRows.draft(owner(), NOW);
        booking.changeCustomerNote("Cycle has a lock, code 4321", NOW);
        assertThat(booking.toString())
                .contains(booking.getId().toString(), "DRAFT")
                .doesNotContain("4321", booking.getReference());
    }

    @Test
    void everyChangeIsRecordedForTheTimelineAndARefusedOneIsNot() {
        Booking booking = BookingRows.draft(owner(), NOW);
        booking.recordQuote(85_800, 0, BookingRows.SETTINGS_VERSION, NOW.plusSeconds(600), NOW);
        booking.moveTo(AWAITING_PAYMENT, StatusActor.STUDENT, NOW);
        assertThatThrownBy(() -> booking.moveTo(PICKED_UP, StatusActor.STAFF, NOW))
                .isInstanceOf(BookingTransitionException.class);
        booking.moveTo(CONFIRMED, StatusActor.WEBHOOK, NOW.plusSeconds(5));

        assertThat(booking.pendingStatusEvents())
                .extracting(
                        BookingStatusEvent::getBookingId,
                        BookingStatusEvent::getFromStatus,
                        BookingStatusEvent::getToStatus,
                        BookingStatusEvent::getActor)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                booking.getId(), null, DRAFT, StatusActor.STUDENT),
                        org.assertj.core.groups.Tuple.tuple(
                                booking.getId(), DRAFT, AWAITING_PAYMENT, StatusActor.STUDENT),
                        org.assertj.core.groups.Tuple.tuple(
                                booking.getId(), AWAITING_PAYMENT, CONFIRMED, StatusActor.WEBHOOK));
        assertThat(booking.takePendingStatusEvents()).hasSize(3);
        assertThat(booking.pendingStatusEvents()).isEmpty();
    }

    @Test
    void aRefusedNoteChangesNothing() {
        Booking booking = BookingRows.draft(owner(), NOW);
        booking.recordQuote(85_800, 0, BookingRows.SETTINGS_VERSION, NOW.plusSeconds(600), NOW);
        booking.moveTo(AWAITING_PAYMENT, StatusActor.STUDENT, NOW);
        assertThatThrownBy(() -> booking.moveTo(DRAFT, StatusActor.STAFF, "Line\nbreak", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(booking.getStatus()).isEqualTo(AWAITING_PAYMENT);
        assertThat(booking.getQuoteExpiresAt()).isNotNull();
        assertThat(booking.pendingStatusEvents()).hasSize(2);
    }

    private static UserAccount owner() {
        return new UserAccount("Student", "+919876543210", NOW);
    }
}
