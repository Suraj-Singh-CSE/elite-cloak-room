package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.payment.Payment;
import com.elitecloakroom.api.payment.PaymentRepository;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Charges on a paid booking, their lines, and payments that pay the booking or one charge. */
@SpringBootTest
class BookingChargeRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final Instant EXPIRES = NOW.plusSeconds(1800);

    @Autowired private BookingRepository bookings;
    @Autowired private BookingChargeRepository charges;
    @Autowired private BookingChargeLineRepository lines;
    @Autowired private PaymentRepository payments;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    private UserAccount asha;
    private UserAccount ravi;
    private Booking booking;

    @BeforeEach
    void createAPaidBooking() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
        booking = paid(asha);
    }

    private Booking paid(UserAccount owner) {
        Booking paid = BookingRows.awaitingPayment(owner, NOW);
        paid.moveTo(BookingStatus.CONFIRMED, StatusActor.WEBHOOK, NOW);
        return bookings.save(paid);
    }

    private BookingCharge extension(Booking of, int weeks) {
        return charges.save(
                BookingCharge.extendStorage(
                        of.getId(),
                        weeks,
                        14_900L * weeks,
                        BookingRows.SETTINGS_VERSION,
                        EXPIRES,
                        NOW));
    }

    @Test
    void storesAnExtensionWithItsLinesAndFindsItOnlyForItsOwner() {
        BookingCharge charge = extension(booking, 4);
        lines.saveAll(
                List.of(
                        new BookingChargeLine(
                                charge.getId(),
                                0,
                                ChargeLineKind.EXTRA_WEEKS,
                                "4 weeks × ₹149",
                                4,
                                14_900)));

        BookingCharge found = charges.findByIdForOwner(charge.getId(), asha.getId()).orElseThrow();
        assertThat(found.getKind()).isEqualTo(ChargeKind.EXTEND_STORAGE);
        assertThat(found.getStatus()).isEqualTo(ChargeStatus.PENDING_PAYMENT);
        assertThat(found.getAmountPaise()).isEqualTo(59_600);
        assertThat(found.getReturnDate()).isNull();
        assertThat(charges.findPendingByBookingIdForOwner(booking.getId(), asha.getId()))
                .contains(found);
        assertThat(lines.findByChargeIdForOwner(charge.getId(), asha.getId()))
                .singleElement()
                .satisfies(line -> assertThat(line.getAmountPaise()).isEqualTo(59_600));

        // Another student finds nothing.
        assertThat(charges.findByIdForOwner(charge.getId(), ravi.getId())).isEmpty();
        assertThat(charges.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(charges.findPendingByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(lines.findByChargeIdForOwner(charge.getId(), ravi.getId())).isEmpty();
    }

    @Test
    void storesALaterReturnWithItsDateAndSlot() {
        BookingCharge charge =
                charges.save(
                        BookingCharge.returnChange(
                                booking.getId(),
                                2,
                                29_800,
                                LocalDate.of(2027, 8, 10),
                                "midday",
                                BookingRows.SETTINGS_VERSION,
                                EXPIRES,
                                NOW));
        BookingCharge found = charges.findForSystemById(charge.getId()).orElseThrow();
        assertThat(found.getKind()).isEqualTo(ChargeKind.RETURN_CHANGE);
        assertThat(found.getReturnDate()).isEqualTo(LocalDate.of(2027, 8, 10));
        assertThat(found.getReturnSlotId()).isEqualTo("midday");
    }

    @Test
    void aChargeEndsOnceAndOnlyOneWaitsForPaymentPerBooking() {
        BookingCharge first = extension(booking, 1);
        assertThatThrownBy(() -> extension(booking, 2))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("booking_charges_one_pending_key");

        first.cancel(NOW.plusSeconds(10));
        charges.save(first);
        BookingCharge second = extension(booking, 2);
        second.markPaid(NOW.plusSeconds(20));
        charges.save(second);
        assertThat(charges.findForSystemById(second.getId()).orElseThrow().getPaidAt())
                .isEqualTo(NOW.plusSeconds(20));
        assertThatThrownBy(() -> second.expire(NOW.plusSeconds(30)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(charges.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .extracting(BookingCharge::getStatus)
                .containsExactlyInAnyOrder(ChargeStatus.CANCELLED, ChargeStatus.PAID);
    }

    @Test
    void aPaymentPaysTheBookingOrOneChargeOfTheSameBooking() {
        BookingCharge charge = extension(booking, 4);
        Payment forBooking = payments.save(new Payment(booking.getId(), "order_B1", 85_800, NOW));
        Payment forCharge =
                payments.save(
                        Payment.forCharge(
                                booking.getId(), charge.getId(), "order_C1", 59_600, NOW));
        assertThat(forBooking.isForCharge()).isFalse();
        assertThat(forCharge.getChargeId()).isEqualTo(charge.getId());

        assertThat(payments.findByBookingIdForOwner(booking.getId(), asha.getId()))
                .containsExactlyInAnyOrder(forBooking, forCharge);
        assertThat(payments.findBookingPaymentsForOwner(booking.getId(), asha.getId()))
                .containsExactly(forBooking);
        assertThat(payments.findByChargeIdForOwner(charge.getId(), asha.getId()))
                .containsExactly(forCharge);
        assertThat(payments.findForSystemByChargeId(charge.getId())).containsExactly(forCharge);
        assertThat(payments.findByIdForOwner(forCharge.getId(), asha.getId())).isPresent();
        // Another student finds none of them.
        assertThat(payments.findByChargeIdForOwner(charge.getId(), ravi.getId())).isEmpty();
        assertThat(payments.findBookingPaymentsForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(payments.findByIdForOwner(forCharge.getId(), ravi.getId())).isEmpty();

        // A charge of another booking is refused, even of the same student.
        Booking other = paid(asha);
        assertThatThrownBy(
                        () ->
                                payments.save(
                                        Payment.forCharge(
                                                other.getId(),
                                                charge.getId(),
                                                "order_C2",
                                                59_600,
                                                NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_charge_fkey");
        // So is a charge that does not exist.
        assertThatThrownBy(
                        () ->
                                payments.save(
                                        Payment.forCharge(
                                                booking.getId(),
                                                UUID.randomUUID(),
                                                "order_C3",
                                                59_600,
                                                NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_charge_fkey");
        // A charge with a payment cannot be deleted.
        assertThatThrownBy(
                        () ->
                                jdbc.sql("delete from booking_charges where id = ?")
                                        .param(charge.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theExpiryClaimSkipsAChargeWithAPaymentOnItsWay() {
        BookingCharge charge = extension(booking, 1);
        assertThat(charges.claimExpiredForSystem(EXPIRES)).isEmpty();
        assertThat(charges.claimExpiredForSystem(EXPIRES.plusSeconds(1))).contains(charge.getId());
        jdbc.sql(
                        "insert into payments (booking_id, charge_id, provider_order_id,"
                                + " provider_payment_id, amount_paise, status, created_at,"
                                + " updated_at) values (?, ?, 'order_C9', 'pay_C9', 14900,"
                                + " 'AUTHORIZED', ?, ?)")
                .params(
                        booking.getId(),
                        charge.getId(),
                        java.sql.Timestamp.from(NOW),
                        java.sql.Timestamp.from(NOW))
                .update();
        assertThat(charges.claimExpiredForSystem(EXPIRES.plusSeconds(1))).isEmpty();
    }

    @Test
    void theCodeRefusesImpossibleCharges() {
        assertThatThrownBy(
                        () ->
                                BookingCharge.extendStorage(
                                        booking.getId(),
                                        0,
                                        100,
                                        BookingRows.SETTINGS_VERSION,
                                        EXPIRES,
                                        NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                BookingCharge.extendStorage(
                                        booking.getId(),
                                        1,
                                        0,
                                        BookingRows.SETTINGS_VERSION,
                                        EXPIRES,
                                        NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                BookingCharge.extendStorage(
                                        booking.getId(),
                                        1,
                                        100,
                                        BookingRows.SETTINGS_VERSION,
                                        NOW,
                                        NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new BookingChargeLine(
                                        UUID.randomUUID(),
                                        0,
                                        ChargeLineKind.EXTRA_WEEKS,
                                        "x",
                                        1,
                                        -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    extra_weeks = 0                                   | booking_charges_extra_weeks_check
                    amount_paise = 0                                  | booking_charges_amount_paise_check
                    kind = 'REFUND'                                   | booking_charges_kind_check
                    status = 'LOST'                                   | booking_charges_status_check
                    status = 'PAID'                                   | booking_charges_paid_check
                    paid_at = created_at                              | booking_charges_paid_check
                    currency = 'USD'                                  | booking_charges_currency_check
                    return_date = '2027-08-10'                        | booking_charges_return_check
                    kind = 'RETURN_CHANGE'                            | booking_charges_return_check
                    kind = 'RETURN_CHANGE', return_date = '2027-08-10', return_slot_id = 'Mid Day' | booking_charges_return_slot_id_check
                    settings_version = 'v1'                           | booking_charges_settings_version_check
                    quote_expires_at = created_at                     | booking_charges_quote_expires_at_check
                    updated_at = created_at - interval '1 second'     | booking_charges_updated_at_check
                    """)
    void refusesChargesThatBreakTheRules(String set, String constraint) {
        extension(booking, 1);
        assertThatThrownBy(() -> jdbc.sql("update booking_charges set " + set).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            textBlock =
                    """
                    'EXTRA_WEEKS', 'x', 1, -100, -100         | booking_charge_lines_unit_paise_check
                    'EXTRA_WEEKS', 'x', 2, 100, 100           | booking_charge_lines_amount_check
                    'DISCOUNT_EARLY_BIRD', 'x', 1, 100, 100   | booking_charge_lines_kind_check
                    'EXTRA_WEEKS', ' x', 1, 100, 100          | booking_charge_lines_label_check
                    'EXTRA_WEEKS', 'x', 0, 100, 0             | booking_charge_lines_quantity_check
                    """)
    void refusesLinesThatBreakTheRules(String values, String constraint) {
        BookingCharge charge = extension(booking, 1);
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into booking_charge_lines (charge_id,"
                                                        + " position, kind, label, quantity,"
                                                        + " unit_paise, amount_paise) values (?, 0, "
                                                        + values
                                                        + ")")
                                        .param(charge.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
