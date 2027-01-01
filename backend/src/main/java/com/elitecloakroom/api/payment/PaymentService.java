package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starting a payment and checking what the checkout sends back. Neither ever confirms a booking:
 * only {@link RazorpayWebhookService}, from a webhook signed by Razorpay, does.
 *
 * <p>Both read the booking only with the owner's user ID, so another student's booking answers 404
 * like one that does not exist. The amount always comes from the booking that the server priced
 * (part 3.1), never from the request.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** Orders that may be paid again: Razorpay lets a failed try be followed by another. */
    private static final Set<PaymentStatus> REUSABLE =
            EnumSet.of(PaymentStatus.CREATED, PaymentStatus.FAILED);

    /** Money is on its way or taken: no new order until the webhook has spoken. */
    private static final Set<PaymentStatus> IN_PROGRESS =
            EnumSet.of(PaymentStatus.AUTHORIZED, PaymentStatus.CAPTURED);

    /**
     * What the checkout of Razorpay needs.
     *
     * @param keyId the public key id ({@code rzp_test_...})
     * @param orderId the Razorpay order ({@code order_...})
     * @param amountPaise the total of the booking
     * @param currency {@code INR}
     * @param bookingReference the Booking ID, for the checkout's description
     * @param prefill the name of the student, to fill in the checkout
     */
    public record StartedPayment(
            String keyId,
            String orderId,
            long amountPaise,
            String currency,
            String bookingReference,
            Prefill prefill) {}

    /** Only the name; the checkout asks for the rest itself. */
    public record Prefill(String name) {}

    /** What the website shows after the checkout: {@code processing} until the webhook confirms. */
    public enum CheckoutStatus {
        PROCESSING,
        CONFIRMED
    }

    private final PaymentSwitch onOff;
    private final RazorpayCredentials credentials;
    private final RazorpayClient razorpay;
    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final UserAccountRepository users;
    private final RateLimiter rateLimiter;
    private final AuditLog audit;
    private final PaymentProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    PaymentService(
            PaymentSwitch onOff,
            RazorpayCredentials credentials,
            RazorpayClient razorpay,
            BookingRepository bookings,
            PaymentRepository payments,
            UserAccountRepository users,
            RateLimiter rateLimiter,
            AuditLog audit,
            PaymentProperties properties,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.onOff = onOff;
        this.credentials = credentials;
        this.razorpay = razorpay;
        this.bookings = bookings;
        this.payments = payments;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    /**
     * Makes a Razorpay order for the booking, or gives back the one made a moment ago for the same
     * amount, so a double click makes one order. The booking row stays locked while Razorpay
     * answers (at most the read timeout), so two clicks at once cannot make two orders.
     *
     * @throws PaymentException 503 while payments are off or Razorpay fails, 404 for a booking that
     *     is not the user's, 409 when it is not waiting for payment or its price has expired, 429
     */
    public StartedPayment startPayment(UUID userId, UUID bookingId, InetAddress ip, String agent) {
        requireOn();
        limit("payment-start-user", userId, properties.startPerUser());
        StartedPayment started =
                transaction.execute(status -> startLocked(userId, bookingId, ip, agent));
        return started;
    }

    private StartedPayment startLocked(UUID userId, UUID bookingId, InetAddress ip, String agent) {
        Instant now = clock.instant();
        Booking booking =
                bookings.findByIdAndUserIdForUpdate(bookingId, userId)
                        .orElseThrow(PaymentException::bookingNotFound);
        if (booking.getStatus() != BookingStatus.AWAITING_PAYMENT
                || booking.getTotalPaise() <= 0
                || !Booking.CURRENCY.equals(booking.getCurrency())) {
            throw PaymentException.notPayable();
        }
        if (booking.getQuoteExpiresAt() == null || !booking.getQuoteExpiresAt().isAfter(now)) {
            throw PaymentException.quoteExpired();
        }
        List<Payment> tries = payments.findByBookingIdForOwner(bookingId, userId);
        if (tries.stream().anyMatch(payment -> IN_PROGRESS.contains(payment.getStatus()))) {
            throw PaymentException.inProgress();
        }
        Optional<Payment> reusable =
                tries.stream()
                        .filter(payment -> REUSABLE.contains(payment.getStatus()))
                        .filter(payment -> payment.getAmountPaise() == booking.getTotalPaise())
                        .max(Comparator.comparing(Payment::getCreatedAt));
        Payment payment;
        if (reusable.isPresent()) {
            payment = reusable.get();
            log.info(
                    "Razorpay order reused. bookingId={} paymentId={}", bookingId, payment.getId());
        } else {
            String orderId;
            try {
                orderId =
                        razorpay.createOrder(
                                booking.getTotalPaise(), booking.getReference(), booking.getId());
            } catch (RazorpayException failed) {
                log.warn(
                        "Razorpay order not created. bookingId={} {}",
                        bookingId,
                        failed.getMessage());
                throw PaymentException.providerUnavailable();
            }
            payment =
                    payments.save(
                            new Payment(booking.getId(), orderId, booking.getTotalPaise(), now));
            audit.record(
                    AuditEventType.PAYMENT_ORDER_CREATED,
                    userId,
                    ip,
                    agent,
                    Map.of(
                            "bookingId", booking.getId(),
                            "paymentId", payment.getId(),
                            "amountPaise", payment.getAmountPaise()));
        }
        String name = users.findById(userId).map(user -> user.getFullName()).orElse(null);
        return new StartedPayment(
                credentials.keyId(),
                payment.getProviderOrderId(),
                payment.getAmountPaise(),
                payment.getCurrency(),
                booking.getReference(),
                new Prefill(name));
    }

    /**
     * Checks the answer of the checkout: the order must be one of this booking, and the signature
     * (HMAC-SHA256 of {@code order_id|payment_id} with the key secret) must match. Then records the
     * payment id if none is known yet. The booking is never confirmed here: that is the webhook's
     * job, so a forged or replayed answer cannot confirm anything.
     *
     * @return {@link CheckoutStatus#CONFIRMED} if the webhook has confirmed the booking already,
     *     otherwise {@link CheckoutStatus#PROCESSING}
     * @throws PaymentException 400 {@code payment-not-verified} (audited as {@code
     *     WEBHOOK_REJECTED} with source {@code checkout}), 404, 429, 503
     */
    public CheckoutStatus verifyCheckout(
            UUID userId,
            UUID bookingId,
            String orderId,
            String paymentId,
            String signature,
            InetAddress ip,
            String agent) {
        requireOn();
        limit("payment-verify-user", userId, properties.verifyPerUser());

        // Reading only, so a refusal can be audited outside any transaction.
        Booking booking =
                bookings.findByIdAndUserId(bookingId, userId)
                        .orElseThrow(PaymentException::bookingNotFound);
        boolean ours =
                orderId != null
                        && RazorpayClient.ORDER_ID.matcher(orderId).matches()
                        && payments.findByBookingIdForOwner(bookingId, userId).stream()
                                .anyMatch(payment -> payment.getProviderOrderId().equals(orderId));
        boolean valid =
                ours
                        && paymentId != null
                        && RazorpayClient.PAYMENT_ID.matcher(paymentId).matches()
                        && RazorpaySignatures.checkoutValid(
                                orderId, paymentId, signature, credentials.keySecret());
        if (!valid) {
            audit.record(
                    AuditEventType.WEBHOOK_REJECTED,
                    userId,
                    ip,
                    agent,
                    Map.of(
                            "source",
                            "checkout",
                            "reason",
                            ours ? "bad-signature" : "unknown-order",
                            "bookingId",
                            booking.getId()));
            log.warn("Checkout answer refused. bookingId={}", bookingId);
            throw PaymentException.notVerified();
        }

        return transaction.execute(
                status -> {
                    Payment payment =
                            payments.findForSystemByProviderOrderIdForUpdate(orderId)
                                    .orElseThrow(PaymentException::notVerified);
                    // Checked above already; the row was read again under its lock.
                    if (!payment.getBookingId().equals(booking.getId())) {
                        throw PaymentException.notVerified();
                    }
                    payment.recordCheckoutPaymentId(paymentId, clock.instant());
                    BookingStatus now =
                            bookings.findByIdAndUserId(bookingId, userId)
                                    .map(Booking::getStatus)
                                    .orElseThrow(PaymentException::bookingNotFound);
                    return now.isPaid() ? CheckoutStatus.CONFIRMED : CheckoutStatus.PROCESSING;
                });
    }

    private void requireOn() {
        if (!onOff.isOn() || !credentials.canMakeOrders()) {
            throw PaymentException.unavailable();
        }
    }

    private void limit(String bucket, UUID userId, int max) {
        RateLimitDecision decision =
                rateLimiter.check(bucket, userId.toString(), max, properties.userWindow());
        if (!decision.allowed()) {
            throw PaymentException.tooManyAttempts(decision.retryAfter());
        }
    }
}
