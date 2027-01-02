package com.elitecloakroom.api.receipt;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingChargeLineRepository;
import com.elitecloakroom.api.booking.BookingPriceLineRepository;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.Visit;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitRepository;
import com.elitecloakroom.api.payment.Payment;
import com.elitecloakroom.api.payment.PaymentRepository;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues payment receipts (D10, D16): one per captured payment, numbered {@code RCPT-<financial
 * year>-<6 digits>}, consecutive in each Indian financial year (April to March, by the date of
 * issue in Asia/Kolkata), without gaps or duplicates.
 *
 * <p>{@link #issueFor} is idempotent: the payment row is locked first ({@code select ... for
 * update}), so two calls for one payment run one after the other and the second finds the receipt
 * of the first. The number comes from {@link ReceiptCounters} in the same transaction, after every
 * check that could fail: a receipt that cannot be made takes no number, and a rollback gives the
 * number back.
 *
 * <p>Everything the receipt shows is copied now: the Booking ID, the payer's name, the storage
 * period, the price lines (of the booking, or of the charge the payment was for), the method and
 * the time of payment. The lines must add up to the amount of the payment, or nothing is issued.
 */
@Service
public class Receipts {

    private static final Logger log = LoggerFactory.getLogger(Receipts.class);

    /** The payment cannot have a receipt (not captured), or its lines do not match it. */
    public static class NotIssuableException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        NotIssuableException(String message) {
            super(message);
        }
    }

    /** A receipt and its lines, in order. */
    public record IssuedReceipt(Receipt receipt, List<ReceiptLine> lines) {}

    private record Line(String label, int quantity, long unitPaise) {}

    private final ReceiptRepository receipts;
    private final ReceiptLineRepository receiptLines;
    private final ReceiptCounters counters;
    private final PaymentRepository payments;
    private final BookingRepository bookings;
    private final BookingPriceLineRepository priceLines;
    private final BookingChargeLineRepository chargeLines;
    private final VisitRepository visits;
    private final UserAccountRepository users;
    private final AuditLog audit;
    private final BusinessSettings settings;
    private final Clock clock;

    Receipts(
            ReceiptRepository receipts,
            ReceiptLineRepository receiptLines,
            ReceiptCounters counters,
            PaymentRepository payments,
            BookingRepository bookings,
            BookingPriceLineRepository priceLines,
            BookingChargeLineRepository chargeLines,
            VisitRepository visits,
            UserAccountRepository users,
            AuditLog audit,
            BusinessSettings settings,
            Clock clock) {
        this.receipts = receipts;
        this.receiptLines = receiptLines;
        this.counters = counters;
        this.payments = payments;
        this.bookings = bookings;
        this.priceLines = priceLines;
        this.chargeLines = chargeLines;
        this.visits = visits;
        this.users = users;
        this.audit = audit;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * The receipt of a captured payment, issued now if it has none yet. For the server (the webhook
     * after a capture, or a download of D10 after an owner-scoped read of the payment): never with
     * an id straight from a request.
     *
     * @throws NotIssuableException if the payment was never captured, or its lines do not add up to
     *     its amount
     * @throws java.util.NoSuchElementException if there is no such payment
     */
    @Transactional
    public IssuedReceipt issueFor(UUID paymentId) {
        Payment payment = payments.findForSystemByIdForUpdate(paymentId).orElseThrow();
        Optional<Receipt> existing = receipts.findForSystemByPaymentId(paymentId);
        if (existing.isPresent()) {
            return new IssuedReceipt(
                    existing.get(), receiptLines.findForSystemByReceiptId(existing.get().getId()));
        }
        if (payment.getCapturedAt() == null) {
            throw new NotIssuableException("Only a captured payment gets a receipt");
        }
        Instant now = clock.instant();
        Booking booking = bookings.findForSystemById(payment.getBookingId()).orElseThrow();
        String payerName = users.findById(booking.getUserId()).orElseThrow().getFullName();
        List<Line> lines = linesOf(payment);
        long subtotal = 0;
        long discount = 0;
        for (Line line : lines) {
            long amount = Math.multiplyExact(line.unitPaise(), (long) line.quantity());
            if (amount < 0) {
                discount = Math.subtractExact(discount, amount);
            } else {
                subtotal = Math.addExact(subtotal, amount);
            }
        }
        if (lines.isEmpty() || subtotal - discount != payment.getAmountPaise()) {
            log.error(
                    "Receipt not issued: lines do not match the payment. paymentId={}",
                    payment.getId());
            throw new NotIssuableException("The lines do not add up to the payment");
        }
        LocalDate[] period = storagePeriod(booking);

        // Last: nothing after this can fail for a reason of the payment, so no number is wasted;
        // a rollback for any other reason gives it back.
        String year = FinancialYear.of(now, settings.business().timeZone());
        int sequence = counters.next(year, now);
        Receipt receipt =
                receipts.save(
                        new Receipt(
                                payment.getId(),
                                year,
                                sequence,
                                now,
                                booking.getReference(),
                                payerName,
                                period[0],
                                period[1],
                                subtotal,
                                discount,
                                payment.getMethod(),
                                payment.getCapturedAt()));
        List<ReceiptLine> saved = new ArrayList<>();
        for (int position = 0; position < lines.size(); position++) {
            Line line = lines.get(position);
            saved.add(
                    new ReceiptLine(
                            receipt.getId(),
                            position,
                            line.label(),
                            line.quantity(),
                            line.unitPaise()));
        }
        saved = receiptLines.saveAll(saved);
        audit.record(
                AuditEventType.RECEIPT_ISSUED,
                booking.getUserId(),
                null,
                null,
                Map.of(
                        "receiptId",
                        receipt.getId(),
                        "paymentId",
                        payment.getId(),
                        "number",
                        receipt.getNumber()));
        log.info("Receipt issued. receiptId={} paymentId={}", receipt.getId(), payment.getId());
        return new IssuedReceipt(receipt, List.copyOf(saved));
    }

    private List<Line> linesOf(Payment payment) {
        if (payment.isForCharge()) {
            return chargeLines.findForSystemByChargeId(payment.getChargeId()).stream()
                    .map(l -> new Line(l.getLabel(), l.getQuantity(), l.getUnitPaise()))
                    .toList();
        }
        return priceLines.findForSystemByBookingId(payment.getBookingId()).stream()
                .map(l -> new Line(l.getLabel(), l.getQuantity(), l.getUnitPaise()))
                .toList();
    }

    /**
     * From the pick-up date (day 1) to the last day of storage: the included days and the extra
     * weeks as the booking has them now. Both {@code null} without a pick-up.
     */
    private LocalDate[] storagePeriod(Booking booking) {
        Optional<Visit> pickup =
                visits.findForSystemByBookingId(booking.getId()).stream()
                        .filter(visit -> visit.getKind() == VisitKind.PICKUP)
                        .findFirst();
        if (pickup.isEmpty()) {
            return new LocalDate[] {null, null};
        }
        LocalDate from = pickup.get().getVisitDate();
        LocalDate to =
                from.plusDays(booking.getStorageDays() - 1L).plusWeeks(booking.getExtraWeeks());
        return new LocalDate[] {from, to};
    }
}
