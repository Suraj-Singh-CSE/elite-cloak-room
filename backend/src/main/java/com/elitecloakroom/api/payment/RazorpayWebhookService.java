package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.StatusActor;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Handles a Razorpay webhook whose signature {@link RazorpayWebhookController} has already checked.
 * The only place that confirms a booking.
 *
 * <p>Everything runs in one transaction: the event is recorded first ({@code recordIfNew}, so a
 * repeated event id does nothing), then the payment is locked by its order id, then the booking.
 * Two webhooks for the same payment at once therefore run one after the other, and a booking is
 * confirmed once. A refund is asked for inside the same transaction: if Razorpay fails, everything
 * is rolled back, the webhook answers 500 and Razorpay sends it again; the refund's idempotency key
 * makes the second try safe.
 *
 * <table>
 *   <caption>Events</caption>
 *   <tr><th>Event</th><th>What happens</th></tr>
 *   <tr><td>payment.authorized</td><td>payment AUTHORIZED; nothing else (capture is automatic)</td></tr>
 *   <tr><td>payment.captured, order.paid</td><td>amounts checked, payment CAPTURED, booking
 *       CONFIRMED if it waits for payment; otherwise a full refund</td></tr>
 *   <tr><td>payment.failed</td><td>payment FAILED with a short reason</td></tr>
 *   <tr><td>refund.processed</td><td>payment REFUNDED or PARTIALLY_REFUNDED</td></tr>
 *   <tr><td>anything else</td><td>IGNORED</td></tr>
 * </table>
 *
 * <p>Nothing of the body is stored or logged: only its SHA-256, the event type and our own ids.
 */
@Service
public class RazorpayWebhookService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookService.class);

    /** The form of {@code payment_webhook_events.event_type}. */
    private static final Pattern EVENT_TYPE = Pattern.compile("[a-z_]+(\\.[a-z_]+)*");

    private static final int MAX_EVENT_TYPE = 64;
    private static final String UNKNOWN_TYPE = "unknown";
    private static final int MAX_FAILURE_REASON = 100;

    /** Why a captured payment was given back. */
    enum RefundReason {
        /** The amount or currency of the payment is not that of the order. */
        AMOUNT_MISMATCH,
        /** The booking was priced again after the order was made. */
        TOTAL_CHANGED,
        /** The booking expired, was cancelled or went back to a draft before the money came. */
        BOOKING_NOT_PAYABLE,
        /** The booking was paid already, by another payment. */
        DUPLICATE_PAYMENT;

        String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /** What the controller answers. */
    public enum Result {
        HANDLED,
        REPEATED
    }

    /** The fields of a payment entity that are used; never the contact, the card or the VPA. */
    record RazorpayPaymentData(
            String id,
            String orderId,
            long amountPaise,
            String currency,
            PaymentMethod method,
            String failureReason,
            long amountRefundedPaise) {}

    private final PaymentWebhookEventRepository events;
    private final PaymentRepository payments;
    private final BookingRepository bookings;
    private final RazorpayClient razorpay;
    private final AuditLog audit;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    RazorpayWebhookService(
            PaymentWebhookEventRepository events,
            PaymentRepository payments,
            BookingRepository bookings,
            RazorpayClient razorpay,
            AuditLog audit,
            JsonMapper jsonMapper,
            Clock clock) {
        this.events = events;
        this.payments = payments;
        this.bookings = bookings;
        this.razorpay = razorpay;
        this.audit = audit;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * @param eventId the {@code X-Razorpay-Event-Id} header, already checked for its form
     * @param body the raw body, whose signature was valid
     */
    @Transactional
    public Result handle(String eventId, byte[] body) {
        Instant now = clock.instant();
        JsonNode root = parse(body);
        String type = eventType(root);
        // First, before anything is read: the insert waits for a copy of the same event that is
        // being handled, and then finds it.
        if (events.recordIfNew(eventId, type, sha256(body), now) == 0) {
            log.info("Razorpay webhook repeated, nothing to do. type={}", type);
            return Result.REPEATED;
        }
        PaymentWebhookEvent event =
                events.findByProviderAndProviderEventId(PaymentProvider.RAZORPAY, eventId)
                        .orElseThrow();
        WebhookOutcome outcome = root == null ? WebhookOutcome.FAILED : dispatch(type, root, now);
        event.markProcessed(outcome, now);
        log.info("Razorpay webhook handled. type={} outcome={}", type, outcome);
        return Result.HANDLED;
    }

    private WebhookOutcome dispatch(String type, JsonNode root, Instant now) {
        return switch (type) {
            case "payment.authorized" -> withPayment(root, type, data -> authorized(data, now));
            case "payment.captured", "order.paid" ->
                    withPayment(root, type, data -> captured(data, now));
            case "payment.failed" -> withPayment(root, type, data -> failed(data, now));
            case "refund.processed" -> refundProcessed(root, now);
            default -> WebhookOutcome.IGNORED;
        };
    }

    private interface PaymentHandler {
        WebhookOutcome handle(RazorpayPaymentData data);
    }

    private WebhookOutcome withPayment(JsonNode root, String type, PaymentHandler handler) {
        RazorpayPaymentData data = paymentData(root.path("payload").path("payment").path("entity"));
        if (data == null) {
            log.warn("Razorpay webhook without a usable payment. type={}", type);
            return WebhookOutcome.FAILED;
        }
        return handler.handle(data);
    }

    // --- payment.authorized ----------------------------------------------------------------------

    /**
     * Only noted. Capture is automatic (Razorpay Dashboard, docs/decisions.md), so payment.captured
     * follows; an authorised payment confirms nothing.
     */
    private WebhookOutcome authorized(RazorpayPaymentData data, Instant now) {
        Optional<Payment> found = payments.findForSystemByProviderOrderIdForUpdate(data.orderId());
        if (found.isEmpty()) {
            return notOurs();
        }
        Payment payment = found.get();
        boolean open =
                payment.getStatus() == PaymentStatus.CREATED
                        || payment.getStatus() == PaymentStatus.FAILED;
        if (!open) {
            return WebhookOutcome.IGNORED;
        }
        payment.markAuthorized(data.id(), data.method(), now);
        return WebhookOutcome.PROCESSED;
    }

    // --- payment.captured and order.paid ---------------------------------------------------------

    private WebhookOutcome captured(RazorpayPaymentData data, Instant now) {
        Optional<Payment> found = payments.findForSystemByProviderOrderIdForUpdate(data.orderId());
        if (found.isEmpty()) {
            return notOurs();
        }
        Payment payment = found.get();
        Booking booking = bookings.findForSystemByIdForUpdate(payment.getBookingId()).orElseThrow();

        switch (payment.getStatus()) {
            case CAPTURED, REFUNDED, PARTIALLY_REFUNDED -> {
                if (data.id().equals(payment.getProviderPaymentId())) {
                    // payment.captured and order.paid both come for one payment.
                    return WebhookOutcome.IGNORED;
                }
                // A second payment of the same order: the first one was kept.
                refundInFull(data, RefundReason.DUPLICATE_PAYMENT, payment, booking);
                return WebhookOutcome.PROCESSED;
            }
            default -> {}
        }

        if (data.amountPaise() != payment.getAmountPaise()
                || !Booking.CURRENCY.equals(data.currency())) {
            // Cannot happen with an order of a fixed amount; never confirm on it. The row keeps its
            // status, because it records the amount of the order, not this payment.
            refundInFull(data, RefundReason.AMOUNT_MISMATCH, payment, booking);
            return WebhookOutcome.PROCESSED;
        }

        payment.markCaptured(data.id(), data.method(), now);
        audit.record(
                AuditEventType.PAYMENT_CAPTURED,
                booking.getUserId(),
                null,
                null,
                detail(payment, booking, Map.of("method", method(data))));

        if (booking.getStatus() == BookingStatus.AWAITING_PAYMENT) {
            if (booking.getTotalPaise() != payment.getAmountPaise()
                    || !Booking.CURRENCY.equals(booking.getCurrency())) {
                refundInFull(data, RefundReason.TOTAL_CHANGED, payment, booking);
                return WebhookOutcome.PROCESSED;
            }
            booking.moveTo(BookingStatus.CONFIRMED, StatusActor.WEBHOOK, now);
            // Saved (it is managed already) so that its timeline event is stored with it.
            bookings.save(booking);
            // Slots: the booking keeps the places it reserved when it was priced (part 3.2,
            // SlotReservations.HOLDING_STATUSES has AWAITING_PAYMENT and CONFIRMED alike), so
            // nothing to reserve or release here. The booking API (part 3.3) reserves them only
            // when it moves a booking to AWAITING_PAYMENT (BookingService.quote).
            audit.record(
                    AuditEventType.BOOKING_CONFIRMED,
                    booking.getUserId(),
                    null,
                    null,
                    detail(payment, booking, Map.of()));
            log.info(
                    "Booking confirmed by webhook. bookingId={} paymentId={}",
                    booking.getId(),
                    payment.getId());
            return WebhookOutcome.PROCESSED;
        }
        if (booking.getStatus().isPaid()) {
            // Paid already through another order of the same booking.
            refundInFull(data, RefundReason.DUPLICATE_PAYMENT, payment, booking);
            return WebhookOutcome.PROCESSED;
        }
        // EXPIRED, CANCELLED or back to DRAFT: the booking released its places already
        // (SlotReservations.sync when it was changed, cancelled or its price expired), and a late
        // payment must not take them back, so it is refunded. The expiry job (BookingExpiry)
        // moves an unpaid booking back to DRAFT under findForSystemByIdForUpdate, the lock taken
        // here too, before it releases the places, so the two never cross.
        refundInFull(data, RefundReason.BOOKING_NOT_PAYABLE, payment, booking);
        return WebhookOutcome.PROCESSED;
    }

    /**
     * Gives back the whole payment. Throws if Razorpay refuses, which rolls the webhook back so
     * that Razorpay sends it again.
     */
    private void refundInFull(
            RazorpayPaymentData data, RefundReason reason, Payment payment, Booking booking) {
        razorpay.refund(data.id(), data.amountPaise(), reason.key());
        audit.record(
                AuditEventType.PAYMENT_REFUNDED,
                booking.getUserId(),
                null,
                null,
                detail(
                        payment,
                        booking,
                        Map.of(
                                "stage", "requested",
                                "reason", reason.key(),
                                "amountPaise", data.amountPaise())));
        log.warn(
                "Payment refunded instead of confirming. bookingId={} paymentId={} reason={}",
                booking.getId(),
                payment.getId(),
                reason.key());
    }

    // --- payment.failed --------------------------------------------------------------------------

    private WebhookOutcome failed(RazorpayPaymentData data, Instant now) {
        Optional<Payment> found = payments.findForSystemByProviderOrderIdForUpdate(data.orderId());
        if (found.isEmpty()) {
            return notOurs();
        }
        Payment payment = found.get();
        boolean applies =
                switch (payment.getStatus()) {
                    case CREATED, FAILED -> true;
                    // An authorised payment fails only by itself, not by another try.
                    case AUTHORIZED -> data.id().equals(payment.getProviderPaymentId());
                    default -> false;
                };
        if (!applies) {
            return WebhookOutcome.IGNORED;
        }
        payment.markFailed(data.id(), data.failureReason(), now);
        Booking booking = bookings.findForSystemById(payment.getBookingId()).orElseThrow();
        audit.record(
                AuditEventType.PAYMENT_FAILED,
                booking.getUserId(),
                null,
                null,
                detail(
                        payment,
                        booking,
                        data.failureReason() == null
                                ? Map.of()
                                : Map.of("reason", data.failureReason())));
        return WebhookOutcome.PROCESSED;
    }

    // --- refund.processed ------------------------------------------------------------------------

    private WebhookOutcome refundProcessed(JsonNode root, Instant now) {
        JsonNode refund = root.path("payload").path("refund").path("entity");
        String paymentId = text(refund, "payment_id");
        long refundPaise = amount(refund, "amount");
        if (paymentId == null
                || !RazorpayClient.PAYMENT_ID.matcher(paymentId).matches()
                || refundPaise <= 0) {
            log.warn("Razorpay refund webhook without a usable refund");
            return WebhookOutcome.FAILED;
        }
        RazorpayPaymentData data = paymentData(root.path("payload").path("payment").path("entity"));
        String orderId = data != null && data.id().equals(paymentId) ? data.orderId() : null;
        if (orderId == null) {
            orderId =
                    payments.findForSystemByProviderPaymentId(paymentId)
                            .map(Payment::getProviderOrderId)
                            .orElse(null);
        }
        Optional<Payment> found =
                orderId == null
                        ? Optional.empty()
                        : payments.findForSystemByProviderOrderIdForUpdate(orderId);
        if (found.isEmpty() || !paymentId.equals(found.get().getProviderPaymentId())) {
            // Not ours, or the refund of a duplicate payment, which has no row of its own.
            log.info("Razorpay refund of a payment without a row, nothing to record");
            return WebhookOutcome.IGNORED;
        }
        Payment payment = found.get();
        if (payment.getStatus() != PaymentStatus.CAPTURED
                && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            return WebhookOutcome.IGNORED;
        }
        long total =
                data != null && data.id().equals(paymentId) && data.amountRefundedPaise() > 0
                        ? data.amountRefundedPaise()
                        : payment.getRefundedPaise() + refundPaise;
        if (total <= payment.getRefundedPaise()) {
            return WebhookOutcome.IGNORED;
        }
        if (total > payment.getAmountPaise()) {
            log.warn("Razorpay refund above the payment. paymentId={}", payment.getId());
            return WebhookOutcome.FAILED;
        }
        payment.markRefunded(total, now);
        Booking booking = bookings.findForSystemById(payment.getBookingId()).orElseThrow();
        audit.record(
                AuditEventType.PAYMENT_REFUNDED,
                booking.getUserId(),
                null,
                null,
                detail(
                        payment,
                        booking,
                        Map.of(
                                "stage",
                                "processed",
                                "refundedPaise",
                                total,
                                "full",
                                total == payment.getAmountPaise())));
        return WebhookOutcome.PROCESSED;
    }

    // --- Reading the body ------------------------------------------------------------------------

    private JsonNode parse(byte[] body) {
        try {
            JsonNode root = jsonMapper.readTree(body);
            return root != null && root.isObject() ? root : null;
        } catch (JacksonException notJson) {
            return null;
        }
    }

    private static String eventType(JsonNode root) {
        String type = root == null ? null : text(root, "event");
        return type != null && type.length() <= MAX_EVENT_TYPE && EVENT_TYPE.matcher(type).matches()
                ? type
                : UNKNOWN_TYPE;
    }

    private static RazorpayPaymentData paymentData(JsonNode entity) {
        String id = text(entity, "id");
        String orderId = text(entity, "order_id");
        long amount = amount(entity, "amount");
        if (id == null
                || !RazorpayClient.PAYMENT_ID.matcher(id).matches()
                || orderId == null
                || !RazorpayClient.ORDER_ID.matcher(orderId).matches()
                || amount <= 0) {
            return null;
        }
        return new RazorpayPaymentData(
                id,
                orderId,
                amount,
                text(entity, "currency"),
                methodKind(text(entity, "method")),
                failureReason(entity),
                Math.max(0, amount(entity, "amount_refunded")));
    }

    /** The kind only: never {@code vpa}, {@code card} or {@code bank} details. */
    static PaymentMethod methodKind(String method) {
        if (method == null) {
            return null;
        }
        return switch (method.toLowerCase(Locale.ROOT)) {
            case "upi" -> PaymentMethod.UPI;
            case "card" -> PaymentMethod.CARD;
            case "netbanking" -> PaymentMethod.NETBANKING;
            case "wallet" -> PaymentMethod.WALLET;
            case "emi", "cardless_emi" -> PaymentMethod.EMI;
            case "paylater" -> PaymentMethod.PAYLATER;
            default -> PaymentMethod.OTHER;
        };
    }

    /**
     * Razorpay's short reason ({@code error_reason}, else {@code error_code}), such as {@code
     * payment_cancelled}. Letters, {@code _}, {@code -}, {@code .} and spaces only, so no number of
     * any kind gets through; the free text {@code error_description} is never used.
     */
    static String failureReason(JsonNode entity) {
        String reason = text(entity, "error_reason");
        if (reason == null) {
            reason = text(entity, "error_code");
        }
        if (reason == null) {
            return null;
        }
        String clean =
                reason.toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z_. -]", "")
                        .replaceAll("\\s+", " ");
        clean = clean.strip();
        if (clean.length() > MAX_FAILURE_REASON) {
            clean = clean.substring(0, MAX_FAILURE_REASON).strip();
        }
        return clean.isEmpty() ? null : clean;
    }

    private static String method(RazorpayPaymentData data) {
        return data.method() == null ? "UNKNOWN" : data.method().name();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static long amount(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isIntegralNumber() && value.canConvertToLong()
                ? value.longValue()
                : -1;
    }

    private static Map<String, Object> detail(
            Payment payment, Booking booking, Map<String, Object> more) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("source", "webhook");
        detail.put("bookingId", booking.getId());
        detail.put("paymentId", payment.getId());
        detail.putAll(more);
        return detail;
    }

    private static WebhookOutcome notOurs() {
        // A payment of another integration on the same Razorpay account, or a payment link.
        log.warn("Razorpay webhook for an order that is not ours");
        return WebhookOutcome.IGNORED;
    }

    static byte[] sha256(byte[] body) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(body);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
