package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class BookingRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00.123456Z");

    @Autowired private BookingRepository bookings;
    @Autowired private BookingReferences references;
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
    void storesADraftAndFindsItOnlyForItsOwner() {
        Booking draft =
                new Booking(
                        references.newReference(), asha.getId(), BookingPlan.BASIC, "lpu", 60, NOW);
        draft.changeCustomerNote("Mattress is double-size,\ncycle has a lock", NOW);
        draft.changeDraftStep(3, NOW);
        bookings.save(draft);

        Booking found = bookings.findByIdAndUserId(draft.getId(), asha.getId()).orElseThrow();
        assertThat(found.getReference()).isEqualTo(draft.getReference()).startsWith("ECR-");
        assertThat(found.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(found.getPlan()).isEqualTo(BookingPlan.BASIC);
        assertThat(found.getStorageDays()).isEqualTo(60);
        assertThat(found.getCurrency()).isEqualTo("INR");
        assertThat(found.getTotalPaise()).isZero();
        assertThat(found.getDraftStep()).isEqualTo(3);
        assertThat(found.getCustomerNote()).contains("\n");
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getId().version()).isEqualTo(4);
        assertThat(
                        bookings.findByReferenceAndUserId(draft.getReference(), asha.getId())
                                .orElseThrow())
                .isEqualTo(found);

        // Another student finds nothing, by ID or by reference, as if it did not exist.
        assertThat(bookings.findByIdAndUserId(draft.getId(), ravi.getId())).isEmpty();
        assertThat(bookings.findByReferenceAndUserId(draft.getReference(), ravi.getId())).isEmpty();
        assertThat(bookings.findByUserIdOrderByCreatedAtDescIdDesc(ravi.getId(), Limit.of(10)))
                .isEmpty();
        assertThat(bookings.existsByReference(draft.getReference())).isTrue();
        assertThat(bookings.findForSystemById(draft.getId())).isPresent();
    }

    @Test
    void listsTheBookingsOfAUserTheNewestFirst() {
        Booking older = bookings.save(BookingRows.draft(asha, NOW));
        Booking newer = bookings.save(BookingRows.draft(asha, NOW.plusSeconds(60)));
        bookings.save(BookingRows.draft(ravi, NOW.plusSeconds(120)));

        assertThat(bookings.findByUserIdOrderByCreatedAtDescIdDesc(asha.getId(), Limit.of(10)))
                .containsExactly(newer, older);
        assertThat(bookings.findByUserIdOrderByCreatedAtDescIdDesc(asha.getId(), Limit.of(1)))
                .containsExactly(newer);
    }

    @Test
    void storesTheWholeWayFromDraftToDelivered() {
        Booking booking = bookings.save(BookingRows.awaitingPayment(asha, NOW));
        Booking stored = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(stored.getSubtotalPaise()).isEqualTo(85_800);
        assertThat(stored.getTotalPaise()).isEqualTo(85_800);
        assertThat(stored.getSettingsVersion()).isEqualTo(BookingRows.SETTINGS_VERSION);
        assertThat(stored.getQuoteExpiresAt()).isEqualTo(NOW.plusSeconds(900));

        for (BookingStatus next :
                List.of(
                        BookingStatus.CONFIRMED,
                        BookingStatus.PICKED_UP,
                        BookingStatus.IN_STORAGE,
                        BookingStatus.OUT_FOR_DELIVERY,
                        BookingStatus.DELIVERED)) {
            Booking current =
                    bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
            current.moveTo(next, StatusActor.SYSTEM, NOW.plusSeconds(30));
            bookings.save(current);
        }
        Booking delivered = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        assertThat(delivered.getStatus()).isEqualTo(BookingStatus.DELIVERED);
        assertThat(delivered.getConfirmedAt()).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    void storesACancellation() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        Booking stored = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        stored.cancel("Cancelled by the student", StatusActor.SYSTEM, NOW.plusSeconds(5));
        bookings.save(stored);

        Booking cancelled = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.getCancelReason()).isEqualTo("Cancelled by the student");
    }

    @Test
    void refusesAnUpdateOfAnOldCopy() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        Booking first = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        Booking second = bookings.findByIdAndUserId(booking.getId(), asha.getId()).orElseThrow();
        first.changePacking(true, NOW);
        bookings.save(first);
        second.changeStorage(2, NOW);
        assertThatThrownBy(() -> bookings.save(second))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void locksABookingOnlyForItsOwnerOrForTheSystem() {
        Booking booking = bookings.save(BookingRows.draft(asha, NOW));
        transactions.executeWithoutResult(
                status -> {
                    assertThat(bookings.findByIdAndUserIdForUpdate(booking.getId(), asha.getId()))
                            .isPresent();
                    assertThat(bookings.findByIdAndUserIdForUpdate(booking.getId(), ravi.getId()))
                            .isEmpty();
                    assertThat(bookings.findForSystemByIdForUpdate(booking.getId())).isPresent();
                });
    }

    @Test
    void refusesADuplicateReference() {
        Booking first = bookings.save(BookingRows.draft(asha, NOW));
        Booking copy =
                new Booking(first.getReference(), ravi.getId(), BookingPlan.BASIC, "lpu", 60, NOW);
        assertThatThrownBy(() -> bookings.save(copy))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("bookings_reference_key");
    }

    @Test
    void refusesToDeleteAUserWithBookings() {
        bookings.save(BookingRows.draft(asha, NOW));
        assertThatThrownBy(() -> users.deleteById(asha.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("bookings_user_id_fkey");
        assertThat(users.findById(asha.getId())).isPresent();
    }

    /** Each line: the SET part of an update of a stored booking, and the constraint it breaks. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '\u0000',
            textBlock =
                    """
                    reference = 'ECR-10245'                              | bookings_reference_check
                    reference = 'ECR-7K3M9QXI'                           | bookings_reference_check
                    plan = 'PREMIUM'                                     | bookings_plan_check
                    status = 'PAID', settings_version = repeat('a', 64)  | bookings_status_check
                    location_id = 'LPU'                                  | bookings_location_id_check
                    draft_step = 6                                       | bookings_draft_step_check
                    storage_days = 0                                     | bookings_storage_days_check
                    extra_weeks = -1                                     | bookings_extra_weeks_check
                    currency = 'USD'                                     | bookings_currency_check
                    subtotal_paise = 100, total_paise = 90               | bookings_total_check
                    subtotal_paise = 100, discount_paise = 10, total_paise = 100 | bookings_total_check
                    subtotal_paise = 100, discount_paise = 150, total_paise = -50 | bookings_total_paise_check
                    discount_paise = -10, total_paise = 10               | bookings_discount_paise_check
                    settings_version = 'v1'                              | bookings_settings_version_check
                    status = 'CONFIRMED', settings_version = repeat('a', 64) | bookings_confirmed_at_check
                    status = 'AWAITING_PAYMENT', quote_expires_at = created_at + interval '1 minute' | bookings_quoted_check
                    status = 'AWAITING_PAYMENT', settings_version = repeat('a', 64) | bookings_quote_expires_at_check
                    confirmed_at = created_at + interval '1 minute'                                 | bookings_confirmed_at_check
                    status = 'CANCELLED'                                 | bookings_cancelled_check
                    cancelled_at = created_at + interval '1 minute'                                 | bookings_cancelled_check
                    cancel_reason = 'No reason'                          | bookings_cancel_reason_check
                    customer_note = ''                                   | bookings_customer_note_check
                    customer_note = repeat('x', 501)                     | bookings_customer_note_check
                    customer_note = concat('Bell', chr(7))             | bookings_customer_note_check
                    updated_at = created_at - interval '1 second'        | bookings_updated_at_check
                    """)
    void refusesRowsThatBreakTheRules(String set, String constraint) {
        bookings.save(BookingRows.draft(asha, NOW));
        assertThatThrownBy(() -> jdbc.sql("update bookings set " + set).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void allowsThePlansOfPhase3bWithoutBuildingThem() {
        bookings.save(BookingRows.draft(asha, NOW));
        assertThat(jdbc.sql("update bookings set plan = 'GROUP'").update()).isEqualTo(1);
        assertThat(jdbc.sql("update bookings set plan = 'CUSTOM'").update()).isEqualTo(1);
    }

    @Test
    void usesTheRandomUuidAndNotACountingNumber() {
        Booking first = bookings.save(BookingRows.draft(asha, NOW));
        Booking second = bookings.save(BookingRows.draft(asha, NOW));
        assertThat(first.getId()).isNotEqualTo(second.getId());
        assertThat(first.getId().version()).isEqualTo(4);
        assertThat(first.getReference()).isNotEqualTo(second.getReference());
    }
}
