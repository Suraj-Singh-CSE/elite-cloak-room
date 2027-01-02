package com.elitecloakroom.api.receipt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.address.AddressLines;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingCharge;
import com.elitecloakroom.api.booking.BookingChargeLine;
import com.elitecloakroom.api.booking.BookingChargeLineRepository;
import com.elitecloakroom.api.booking.BookingChargeRepository;
import com.elitecloakroom.api.booking.BookingPriceLine;
import com.elitecloakroom.api.booking.BookingPriceLineRepository;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.ChargeLineKind;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.booking.StatusActor;
import com.elitecloakroom.api.booking.Visit;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitRepository;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.payment.Payment;
import com.elitecloakroom.api.payment.PaymentMethod;
import com.elitecloakroom.api.payment.PaymentRepository;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Payment receipts: frozen, one per payment, numbered without gaps in each financial year. */
@SpringBootTest
@Import(TestClockConfiguration.class)
class ReceiptsTest {

    private static final Instant PAID = TestClockConfiguration.START;

    @Autowired private Receipts receipts;
    @Autowired private ReceiptRepository receiptRows;
    @Autowired private ReceiptLineRepository receiptLines;
    @Autowired private BookingRepository bookings;
    @Autowired private BookingPriceLineRepository priceLines;
    @Autowired private BookingChargeRepository charges;
    @Autowired private BookingChargeLineRepository chargeLines;
    @Autowired private VisitRepository visits;
    @Autowired private PaymentRepository payments;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;
    @Autowired private MutableClock clock;

    private UserAccount asha;
    private UserAccount ravi;

    @BeforeEach
    void emptyTables() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(PAID);
        asha = BookingRows.user(users, PAID);
        asha.changeEmail("asha@example.com", PAID);
        asha = users.save(asha);
        ravi = BookingRows.user(users, PAID);
    }

    /** A confirmed booking of ₹858 (plan ₹559, cycle ₹299, free visits) paid by UPI. */
    private Payment paidBooking(UserAccount owner) {
        Booking booking = BookingRows.awaitingPayment(owner, PAID);
        booking.moveTo(BookingStatus.CONFIRMED, StatusActor.WEBHOOK, PAID);
        bookings.save(booking);
        priceLines.saveAll(
                List.of(
                        new BookingPriceLine(
                                booking.getId(),
                                0,
                                PriceLineKind.PLAN,
                                "Basic Plan · 60 days",
                                1,
                                55_900),
                        new BookingPriceLine(
                                booking.getId(),
                                1,
                                PriceLineKind.ADD_ON,
                                "Cycle · bulky add-on",
                                1,
                                29_900),
                        new BookingPriceLine(
                                booking.getId(),
                                2,
                                PriceLineKind.VISITS,
                                "Pick-up & drop-off",
                                1,
                                0)));
        visits.save(
                Visit.atAddress(
                        booking.getId(),
                        VisitKind.PICKUP,
                        LocalDate.of(2027, 1, 5),
                        "morning",
                        AddressKind.HOSTEL,
                        "lpu",
                        AddressLines.hostel("BH-4", "512", null),
                        PAID));
        return captured(new Payment(booking.getId(), order(), 85_800, PAID));
    }

    private Payment captured(Payment payment) {
        payment.markCaptured(
                "pay_" + UUID.randomUUID().toString().replace("-", ""), PaymentMethod.UPI, PAID);
        return payments.save(payment);
    }

    private static String order() {
        return "order_" + UUID.randomUUID().toString().replace("-", "");
    }

    private int counter(String year) {
        return jdbc.sql(
                        "select coalesce(max(last_number), 0) from receipt_counters where financial_year = ?")
                .param(year)
                .query(Integer.class)
                .single();
    }

    @Test
    void issuesAFrozenReceiptOnceForACapturedPayment() {
        Payment payment = paidBooking(asha);
        clock.set(PAID.plusSeconds(60));

        Receipts.IssuedReceipt issued = receipts.issueFor(payment.getId());
        Receipt receipt = issued.receipt();
        assertThat(receipt.getNumber()).isEqualTo("RCPT-2026-27-000001");
        assertThat(receipt.getFinancialYear()).isEqualTo("2026-27");
        assertThat(receipt.getSequence()).isEqualTo(1);
        assertThat(receipt.getPayerName()).isEqualTo("Student");
        assertThat(receipt.getBookingReference()).startsWith("ECR-");
        assertThat(receipt.getAmountPaise()).isEqualTo(85_800);
        assertThat(receipt.getSubtotalPaise()).isEqualTo(85_800);
        assertThat(receipt.getDiscountPaise()).isZero();
        assertThat(receipt.getPaymentMethod()).isEqualTo(PaymentMethod.UPI);
        assertThat(receipt.getPaidAt()).isEqualTo(PAID);
        assertThat(receipt.getIssuedAt()).isEqualTo(PAID.plusSeconds(60));
        assertThat(receipt.getServiceFrom()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(receipt.getServiceTo()).isEqualTo(LocalDate.of(2027, 3, 5));
        assertThat(issued.lines())
                .extracting(ReceiptLine::getLabel, ReceiptLine::getAmountPaise)
                .containsExactly(
                        tuple("Basic Plan · 60 days", 55_900L),
                        tuple("Cycle · bulky add-on", 29_900L),
                        tuple("Pick-up & drop-off", 0L));

        // Idempotent: the second call finds the first receipt.
        Receipts.IssuedReceipt again = receipts.issueFor(payment.getId());
        assertThat(again.receipt()).isEqualTo(receipt);
        assertThat(again.lines()).hasSize(3);
        assertThat(jdbc.sql("select count(*) from receipts").query(Integer.class).single())
                .isEqualTo(1);
        assertThat(counter("2026-27")).isEqualTo(1);

        // Nothing personal but the name: no phone, no email.
        String row =
                jdbc.sql("select row_to_json(r)::text from receipts r")
                        .query(String.class)
                        .single();
        assertThat(row).doesNotContain(asha.getPhone(), "asha@example.com", "BH-4");

        // A later change of the name does not reach the receipt.
        UserAccount renamed = users.findById(asha.getId()).orElseThrow();
        renamed.changeFullName("Asha Sharma", PAID.plusSeconds(120));
        users.save(renamed);
        assertThat(receipts.issueFor(payment.getId()).receipt().getPayerName())
                .isEqualTo("Student");
        assertThat(
                        jdbc.sql("select count(*) from audit_events where type = 'RECEIPT_ISSUED'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void onlyTheOwnerReadsAReceipt() {
        Receipt receipt = receipts.issueFor(paidBooking(asha).getId()).receipt();
        assertThat(receiptRows.findByIdForOwner(receipt.getId(), asha.getId())).contains(receipt);
        assertThat(receiptRows.findByPaymentIdForOwner(receipt.getPaymentId(), asha.getId()))
                .contains(receipt);
        assertThat(receiptRows.findForOwner(asha.getId())).containsExactly(receipt);
        assertThat(receiptLines.findByReceiptIdForOwner(receipt.getId(), asha.getId())).hasSize(3);

        assertThat(receiptRows.findByIdForOwner(receipt.getId(), ravi.getId())).isEmpty();
        assertThat(receiptRows.findByPaymentIdForOwner(receipt.getPaymentId(), ravi.getId()))
                .isEmpty();
        assertThat(receiptRows.findForOwner(ravi.getId())).isEmpty();
        assertThat(receiptLines.findByReceiptIdForOwner(receipt.getId(), ravi.getId())).isEmpty();
    }

    @Test
    void aPaymentThatWasNotCapturedOrDoesNotAddUpGetsNoReceiptAndTakesNoNumber() {
        Payment payment = paidBooking(asha);
        Booking booking = bookings.findForSystemById(payment.getBookingId()).orElseThrow();
        Payment open = payments.save(new Payment(booking.getId(), order(), 85_800, PAID));
        assertThatThrownBy(() -> receipts.issueFor(open.getId()))
                .isInstanceOf(Receipts.NotIssuableException.class);

        // Captured for another amount than its lines.
        Payment wrong = captured(new Payment(booking.getId(), order(), 10_000, PAID));
        assertThatThrownBy(() -> receipts.issueFor(wrong.getId()))
                .isInstanceOf(Receipts.NotIssuableException.class);
        assertThat(counter("2026-27")).isZero();

        assertThat(receipts.issueFor(payment.getId()).receipt().getSequence()).isEqualTo(1);
    }

    @Test
    void aChargeIsReceiptedWithItsOwnLines() {
        Payment bookingPayment = paidBooking(asha);
        BookingCharge charge =
                charges.save(
                        BookingCharge.extendStorage(
                                bookingPayment.getBookingId(),
                                4,
                                59_600,
                                BookingRows.SETTINGS_VERSION,
                                PAID.plusSeconds(1800),
                                PAID));
        chargeLines.saveAll(
                List.of(
                        new BookingChargeLine(
                                charge.getId(),
                                0,
                                ChargeLineKind.EXTRA_WEEKS,
                                "4 weeks × ₹149",
                                4,
                                14_900)));
        Payment chargePayment =
                captured(
                        Payment.forCharge(
                                bookingPayment.getBookingId(),
                                charge.getId(),
                                order(),
                                59_600,
                                PAID));

        Receipts.IssuedReceipt first = receipts.issueFor(bookingPayment.getId());
        Receipts.IssuedReceipt second = receipts.issueFor(chargePayment.getId());
        assertThat(second.receipt().getNumber()).isEqualTo("RCPT-2026-27-000002");
        assertThat(second.receipt().getAmountPaise()).isEqualTo(59_600);
        assertThat(second.lines())
                .singleElement()
                .satisfies(
                        line -> {
                            assertThat(line.getQuantity()).isEqualTo(4);
                            assertThat(line.getUnitPaise()).isEqualTo(14_900);
                        });
        assertThat(first.receipt().getBookingReference())
                .isEqualTo(second.receipt().getBookingReference());
    }

    @Test
    void twentyReceiptsIssuedAtOnceGetConsecutiveNumbers() throws Exception {
        List<UUID> paymentIds = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            paymentIds.add(paidBooking(i % 2 == 0 ? asha : ravi).getId());
        }
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Receipt>> results = new ArrayList<>();
        for (UUID paymentId : paymentIds) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return receipts.issueFor(paymentId).receipt();
                            }));
        }
        start.countDown();
        Set<Integer> sequences = new HashSet<>();
        for (Future<Receipt> result : results) {
            sequences.add(result.get().getSequence());
        }
        pool.shutdown();
        assertThat(sequences)
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 20).boxed().toList());
        assertThat(counter("2026-27")).isEqualTo(20);
        assertThat(
                        jdbc.sql("select count(distinct number) from receipts")
                                .query(Integer.class)
                                .single())
                .isEqualTo(20);
    }

    @Test
    void twentyCallsForOnePaymentIssueOneReceipt() throws Exception {
        UUID paymentId = paidBooking(asha).getId();
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Receipt>> results = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return receipts.issueFor(paymentId).receipt();
                            }));
        }
        start.countDown();
        Set<String> numbers = new HashSet<>();
        for (Future<Receipt> result : results) {
            numbers.add(result.get().getNumber());
        }
        pool.shutdown();
        assertThat(numbers).containsExactly("RCPT-2026-27-000001");
        assertThat(counter("2026-27")).isEqualTo(1);
    }

    @Test
    void theFinancialYearChangesAtMidnightOfThe1stOfAprilInIndia() {
        Payment march = paidBooking(asha);
        Payment april = paidBooking(asha);
        Payment aprilToo = paidBooking(ravi);

        // 23:59:59 on 31 March in Asia/Kolkata.
        clock.set(Instant.parse("2027-03-31T18:29:59Z"));
        assertThat(receipts.issueFor(march.getId()).receipt().getNumber())
                .isEqualTo("RCPT-2026-27-000001");
        // 00:00 on 1 April in Asia/Kolkata, still 31 March in UTC: a new year, from 1 again.
        clock.set(Instant.parse("2027-03-31T18:30:00Z"));
        assertThat(receipts.issueFor(april.getId()).receipt().getNumber())
                .isEqualTo("RCPT-2027-28-000001");
        assertThat(receipts.issueFor(aprilToo.getId()).receipt().getNumber())
                .isEqualTo("RCPT-2027-28-000002");
        assertThat(counter("2026-27")).isEqualTo(1);
        assertThat(counter("2027-28")).isEqualTo(2);
    }

    @Test
    void receiptsAndTheirLinesCannotBeChangedOrDeleted() {
        Receipt receipt = receipts.issueFor(paidBooking(asha).getId()).receipt();
        for (String sql :
                List.of(
                        "update receipts set payer_name = 'Someone else'",
                        "delete from receipts",
                        "update receipt_lines set label = 'Free'",
                        "delete from receipt_lines")) {
            assertThatThrownBy(() -> jdbc.sql(sql).update())
                    .as(sql)
                    .hasMessageContaining("cannot be changed or deleted");
        }
        assertThat(receiptRows.findForSystemByPaymentId(receipt.getPaymentId())).isPresent();
        // The payment of a receipt cannot be deleted either.
        assertThatThrownBy(
                        () ->
                                jdbc.sql("delete from payments where id = ?")
                                        .param(receipt.getPaymentId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseChecksNumbersAndYears() {
        Payment payment = paidBooking(asha);
        String insert =
                "insert into receipts (payment_id, financial_year, sequence, number,"
                        + " booking_reference, payer_name, subtotal_paise, discount_paise,"
                        + " amount_paise, paid_at, issued_at) values (?, ?, ?, ?, 'ECR-7K3M9QXD',"
                        + " 'Asha', 100, 0, 100, now(), now())";
        assertThatThrownBy(
                        () ->
                                jdbc.sql(insert)
                                        .params(
                                                payment.getId(),
                                                "2026-27",
                                                1,
                                                "RCPT-2026-27-000002")
                                        .update())
                .hasMessageContaining("receipts_number_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(insert)
                                        .params(
                                                payment.getId(),
                                                "2026-28",
                                                1,
                                                "RCPT-2026-28-000001")
                                        .update())
                .hasMessageContaining("receipts_financial_year_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into receipt_counters (financial_year,"
                                                        + " last_number) values ('2099-01', 1)")
                                        .update())
                .hasMessageContaining("receipt_counters_financial_year_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into receipt_counters (financial_year,"
                                                        + " last_number) values ('2026-27', 0)")
                                        .update())
                .hasMessageContaining("receipt_counters_last_number_check");
    }

    @Test
    void financialYearsRunFromAprilToMarch() {
        assertThat(FinancialYear.of(LocalDate.of(2027, 3, 31))).isEqualTo("2026-27");
        assertThat(FinancialYear.of(LocalDate.of(2027, 4, 1))).isEqualTo("2027-28");
        assertThat(FinancialYear.of(LocalDate.of(2099, 12, 31))).isEqualTo("2099-00");
        assertThat(FinancialYear.of(LocalDate.of(2000, 1, 1))).isEqualTo("1999-00");
        assertThat(Receipt.number("2026-27", 45)).isEqualTo("RCPT-2026-27-000045");
    }
}
