package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The timeline table and the guarantee that a status never changes without its event: the
 * repository stores the events with the booking, and the database refuses a commit that changed a
 * status without one.
 */
@SpringBootTest
class BookingStatusEventRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @Autowired private BookingRepository bookings;
    @Autowired private BookingStatusEventRepository timeline;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate transactions;

    private UserAccount asha;
    private UserAccount ravi;

    @BeforeEach
    void createUsers() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
    }

    @Test
    void storesTheWholeWayWithTheBookingAndOnlyForItsOwner() {
        Booking booking = bookings.save(BookingRows.awaitingPayment(asha, NOW));
        for (BookingStatus next :
                new BookingStatus[] {
                    BookingStatus.CONFIRMED,
                    BookingStatus.PICKED_UP,
                    BookingStatus.IN_STORAGE,
                    BookingStatus.OUT_FOR_DELIVERY,
                    BookingStatus.IN_STORAGE,
                    BookingStatus.OUT_FOR_DELIVERY,
                    BookingStatus.DELIVERED
                }) {
            Booking current =
                    bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
            current.moveTo(next, StatusActor.STAFF, NOW.plusSeconds(60));
            bookings.save(current);
        }

        assertThat(timeline.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .extracting(BookingStatusEvent::getFromStatus, BookingStatusEvent::getToStatus)
                .containsExactly(
                        tuple(null, BookingStatus.DRAFT),
                        tuple(BookingStatus.DRAFT, BookingStatus.AWAITING_PAYMENT),
                        tuple(BookingStatus.AWAITING_PAYMENT, BookingStatus.CONFIRMED),
                        tuple(BookingStatus.CONFIRMED, BookingStatus.PICKED_UP),
                        tuple(BookingStatus.PICKED_UP, BookingStatus.IN_STORAGE),
                        tuple(BookingStatus.IN_STORAGE, BookingStatus.OUT_FOR_DELIVERY),
                        tuple(BookingStatus.OUT_FOR_DELIVERY, BookingStatus.IN_STORAGE),
                        tuple(BookingStatus.IN_STORAGE, BookingStatus.OUT_FOR_DELIVERY),
                        tuple(BookingStatus.OUT_FOR_DELIVERY, BookingStatus.DELIVERED));
        // Another student reads nothing, as if the booking did not exist.
        assertThat(timeline.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
    }

    @Test
    void aCancellationIsRecordedWithItsActor() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        booking.cancel("Cancelled by the student", StatusActor.STUDENT, NOW.plusSeconds(5));
        bookings.save(booking);
        assertThat(timeline.findForSystemByBookingId(booking.getId()))
                .extracting(BookingStatusEvent::getToStatus, BookingStatusEvent::getActor)
                .containsExactly(
                        tuple(BookingStatus.DRAFT, StatusActor.STUDENT),
                        tuple(BookingStatus.CANCELLED, StatusActor.STUDENT));
    }

    @Test
    void savingTwiceStoresEachEventOnce() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        bookings.save(booking);
        Booking again = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        bookings.save(again);
        assertThat(timeline.findForSystemByBookingId(booking.getId())).hasSize(1);
    }

    @Test
    void aStatusChangedWithoutSavingTheBookingFailsTheCommit() {
        Booking booking = bookings.save(BookingRows.awaitingPayment(asha, NOW));
        // Left to dirty checking: the row changes at the flush, but no event is stored.
        assertThatThrownBy(
                        () ->
                                transactions.executeWithoutResult(
                                        status ->
                                                bookings.findForSystemByIdForUpdate(booking.getId())
                                                        .orElseThrow()
                                                        .moveTo(
                                                                BookingStatus.CONFIRMED,
                                                                StatusActor.SYSTEM,
                                                                NOW.plusSeconds(1))))
                .hasStackTraceContaining("bookings_status_event_check");
        assertThat(bookings.findForSystemById(booking.getId()).orElseThrow().getStatus())
                .isEqualTo(BookingStatus.AWAITING_PAYMENT);
    }

    @Test
    void aStatusChangedInSqlWithoutAnEventFailsTheCommit() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update bookings set status = 'EXPIRED' where id = ?")
                                        .param(booking.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("bookings_status_event_check");
        // With its event in the same transaction, the same change commits.
        transactions.executeWithoutResult(
                status -> {
                    jdbc.sql(
                                    "insert into booking_status_events (booking_id, from_status,"
                                            + " to_status, actor) values (?, 'DRAFT', 'EXPIRED',"
                                            + " 'SYSTEM')")
                            .param(booking.getId())
                            .update();
                    jdbc.sql("update bookings set status = 'EXPIRED' where id = ?")
                            .param(booking.getId())
                            .update();
                });
        assertThat(bookings.findForSystemById(booking.getId()).orElseThrow().getStatus())
                .isEqualTo(BookingStatus.EXPIRED);
    }

    @Test
    void aBookingInsertedWithoutItsFirstEventFailsTheCommit() {
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into bookings (reference, user_id, plan,"
                                                        + " location_id, storage_days) values (?,"
                                                        + " ?, 'BASIC', 'lpu', 60)")
                                        .params(BookingRows.reference(), asha.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("bookings_status_event_check");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            textBlock =
                    """
                    'DRAFT', 'DELIVERED', 'STAFF', NULL           | booking_status_events_transition_check
                    'CONFIRMED', 'AWAITING_PAYMENT', 'STAFF', NULL | booking_status_events_transition_check
                    'DRAFT', 'DRAFT', 'STAFF', NULL               | booking_status_events_transition_check
                    'DRAFT', 'LOST', 'STAFF', NULL                | booking_status_events_to_status_check
                    'DRAFT', 'EXPIRED', 'ROBOT', NULL             | booking_status_events_actor_check
                    'DRAFT', 'EXPIRED', 'SYSTEM', ''              | booking_status_events_note_check
                    'DRAFT', 'EXPIRED', 'SYSTEM', ' padded'       | booking_status_events_note_check
                    'DRAFT', 'EXPIRED', 'SYSTEM', repeat('x', 121) | booking_status_events_note_check
                    'DRAFT', 'EXPIRED', 'SYSTEM', 'Call 9876543210' | booking_status_events_note_check
                    'DRAFT', 'EXPIRED', 'SYSTEM', concat('a', chr(10), 'b') | booking_status_events_note_check
                    NULL, 'DRAFT', 'SYSTEM', NULL                 | booking_status_events_one_first_key
                    """)
    void refusesEventsThatBreakTheRules(String values, String constraint) {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into booking_status_events (booking_id,"
                                                        + " from_status, to_status, actor, note)"
                                                        + " values (?, "
                                                        + values
                                                        + ")")
                                        .param(booking.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void eventsCannotBeChanged() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "update booking_status_events set actor = 'STAFF'"
                                                        + " where booking_id = ?")
                                        .param(booking.getId())
                                        .update())
                .hasMessageContaining("cannot be changed");
    }

    @Test
    void theCodeRefusesANoteWithPersonalData() {
        Booking booking = BookingRows.awaitingPayment(asha, NOW);
        assertThatThrownBy(
                        () ->
                                booking.moveTo(
                                        BookingStatus.DRAFT,
                                        StatusActor.STAFF,
                                        "Called +919876543210",
                                        NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(booking.pendingStatusEvents()).hasSize(2);
    }
}
