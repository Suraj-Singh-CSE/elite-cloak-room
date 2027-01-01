package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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

@SpringBootTest
class PaymentRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @Autowired private PaymentRepository payments;
    @Autowired private PaymentWebhookEventRepository webhookEvents;
    @Autowired private BookingRepository bookings;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate transactions;

    private UserAccount asha;
    private UserAccount ravi;
    private Booking booking;

    @BeforeEach
    void createBooking() {
        TestDatabase.deleteAllRows(jdbc);
        asha = BookingRows.user(users, NOW);
        ravi = BookingRows.user(users, NOW);
        booking = bookings.save(BookingRows.awaitingPayment(asha, NOW));
    }

    @Test
    void storesAPaymentAndShowsItOnlyToTheOwner() {
        Payment payment =
                payments.save(new Payment(booking.getId(), "order_Q8xK2m4LZr91aT", 85_800, NOW));

        Payment found = payments.findByBookingIdForOwner(booking.getId(), asha.getId()).getFirst();
        assertThat(found.getStatus()).isEqualTo(PaymentStatus.CREATED);
        assertThat(found.getProvider()).isEqualTo(PaymentProvider.RAZORPAY);
        assertThat(found.getAmountPaise()).isEqualTo(85_800);
        assertThat(found.getCurrency()).isEqualTo("INR");
        assertThat(found.getProviderPaymentId()).isNull();
        assertThat(payments.findByBookingIdForOwner(booking.getId(), ravi.getId())).isEmpty();
        assertThat(payments.findForSystemByBookingId(booking.getId())).containsExactly(payment);
        assertThat(found.toString()).doesNotContain("order_");
    }

    @Test
    void storesTheWayFromOrderToRefund() {
        Payment payment = payments.save(new Payment(booking.getId(), "order_A1", 85_800, NOW));

        Payment stored = payments.findForSystemByProviderPaymentId("pay_B2").orElse(null);
        assertThat(stored).isNull();
        stored = payments.findForSystemByBookingId(booking.getId()).getFirst();
        Instant paid = NOW.plusSeconds(60);
        stored.markCaptured("pay_B2", PaymentMethod.UPI, paid);
        payments.save(stored);

        Payment captured = payments.findForSystemByProviderPaymentId("pay_B2").orElseThrow();
        assertThat(captured.getId()).isEqualTo(payment.getId());
        assertThat(captured.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(captured.getMethod()).isEqualTo(PaymentMethod.UPI);
        assertThat(captured.getCapturedAt()).isEqualTo(paid);

        captured.markRefunded(10_000, paid);
        payments.save(captured);
        Payment partly = payments.findForSystemByProviderPaymentId("pay_B2").orElseThrow();
        assertThat(partly.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        partly.markRefunded(85_800, paid);
        payments.save(partly);
        Payment refunded = payments.findForSystemByProviderPaymentId("pay_B2").orElseThrow();
        assertThat(refunded.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(refunded.getRefundedPaise()).isEqualTo(85_800);
        assertThatThrownBy(() -> refunded.markCaptured("pay_C3", PaymentMethod.CARD, paid))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void storesAFailureWithoutPersonalData() {
        payments.save(new Payment(booking.getId(), "order_A1", 85_800, NOW));
        Payment stored = payments.findForSystemByBookingId(booking.getId()).getFirst();
        stored.markFailed("pay_B2", "Payment was cancelled by the customer", NOW);
        payments.save(stored);
        assertThat(payments.findForSystemByBookingId(booking.getId()).getFirst().getStatus())
                .isEqualTo(PaymentStatus.FAILED);

        // A card number (or a phone number) cannot end up in the reason.
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update payments set failure_reason = ?")
                                        .param("Card 4111111111111111 declined")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_failure_reason_check");
    }

    @Test
    void refusesTheSameRazorpayIdsTwice() {
        Booking other = bookings.save(BookingRows.awaitingPayment(ravi, NOW));
        payments.save(new Payment(booking.getId(), "order_A1", 85_800, NOW));
        assertThatThrownBy(() -> payments.save(new Payment(other.getId(), "order_A1", 85_800, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_provider_order_id_key");

        // Several orders may have no payment id yet.
        payments.save(new Payment(booking.getId(), "order_A2", 85_800, NOW));
        Payment first = byOrderId("order_A1");
        first.markCaptured("pay_B1", PaymentMethod.CARD, NOW);
        payments.save(first);
        Payment second = byOrderId("order_A2");
        second.markCaptured("pay_B1", PaymentMethod.CARD, NOW);
        assertThatThrownBy(() -> payments.save(second))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_provider_payment_id_key");
    }

    /** Each line: the SET part of an update of a stored payment, and the constraint it breaks. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '\u0000',
            textBlock =
                    """
                    provider = 'PAYPAL'                              | payments_provider_check
                    provider_order_id = 'A1'                         | payments_provider_order_id_check
                    provider_payment_id = 'B2'                       | payments_provider_payment_id_check
                    amount_paise = 0                                 | payments_amount_paise_check
                    currency = 'USD'                                 | payments_currency_check
                    status = 'PAID'                                  | payments_status_check
                    method = 'upi@okaxis'                            | payments_method_check
                    status = 'AUTHORIZED'                            | payments_paid_check
                    status = 'CAPTURED', provider_payment_id = 'pay_B2' | payments_captured_at_check
                    captured_at = created_at                         | payments_captured_at_check
                    refunded_paise = 100                             | payments_refunded_paise_check
                    failure_reason = concat('Line', chr(10), 'break') | payments_failure_reason_check
                    """)
    void refusesRowsThatBreakTheRules(String set, String constraint) {
        payments.save(new Payment(booking.getId(), "order_A1", 85_800, NOW));
        assertThatThrownBy(() -> jdbc.sql("update payments set " + set).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    @Test
    void keepsABookingThatHasAPayment() {
        payments.save(new Payment(booking.getId(), "order_A1", 85_800, NOW));
        assertThatThrownBy(
                        () ->
                                jdbc.sql("delete from bookings where id = ?")
                                        .param(booking.getId())
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payments_booking_id_fkey");
    }

    // --- Webhook events --------------------------------------------------------------------------

    @Test
    void recordsAWebhookEventOnce() throws Exception {
        byte[] hash = sha256("{\"event\":\"payment.captured\"}");
        assertThat(webhookEvents.recordIfNew("evt_Q8xK2m4LZr91aT", "payment.captured", hash, NOW))
                .isEqualTo(1);
        assertThat(webhookEvents.recordIfNew("evt_Q8xK2m4LZr91aT", "payment.captured", hash, NOW))
                .isZero();
        assertThat(
                        jdbc.sql("select count(*) from payment_webhook_events")
                                .query(Long.class)
                                .single())
                .isEqualTo(1);

        PaymentWebhookEvent event =
                webhookEvents
                        .findByProviderAndProviderEventId(
                                PaymentProvider.RAZORPAY, "evt_Q8xK2m4LZr91aT")
                        .orElseThrow();
        assertThat(event.hasPayloadSha256(hash)).isTrue();
        assertThat(event.getOutcome()).isNull();
        event.markProcessed(WebhookOutcome.PROCESSED, NOW.plusSeconds(1));
        webhookEvents.save(event);
        assertThat(
                        webhookEvents
                                .findByProviderAndProviderEventId(
                                        PaymentProvider.RAZORPAY, "evt_Q8xK2m4LZr91aT")
                                .orElseThrow()
                                .getOutcome())
                .isEqualTo(WebhookOutcome.PROCESSED);

        // Saving the same event id as a new row is refused by the unique constraint.
        assertThatThrownBy(
                        () ->
                                webhookEvents.save(
                                        new PaymentWebhookEvent(
                                                "evt_Q8xK2m4LZr91aT",
                                                "payment.captured",
                                                hash,
                                                NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payment_webhook_events_provider_event_id_key");
    }

    @Test
    void storesOnlyTheHashOfTheBody() {
        assertThat(
                        jdbc.sql(
                                        "select column_name from information_schema.columns where"
                                                + " table_name = 'payment_webhook_events'")
                                .query(String.class)
                                .list())
                .doesNotContain("payload", "body", "raw_payload");
        assertThatThrownBy(
                        () ->
                                webhookEvents.recordIfNew(
                                        "evt_1", "payment.captured", new byte[31], NOW))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("payment_webhook_events_payload_sha256_check");
        assertThatThrownBy(
                        () ->
                                new PaymentWebhookEvent(
                                        "evt_1", "payment.captured", new byte[16], NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Each line: the SET part of an update of a stored event, and the constraint it breaks. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '\u0000',
            textBlock =
                    """
                    provider = 'STRIPE'                             | payment_webhook_events_provider_check
                    provider_event_id = 'evt 1'                     | payment_webhook_events_provider_event_id_check
                    event_type = 'Payment Captured'                 | payment_webhook_events_event_type_check
                    outcome = 'DONE', processed_at = received_at    | payment_webhook_events_outcome_check
                    outcome = 'PROCESSED'                           | payment_webhook_events_processed_check
                    processed_at = received_at                      | payment_webhook_events_processed_check
                    """)
    void refusesEventsThatBreakTheRules(String set, String constraint) {
        webhookEvents.recordIfNew("evt_1", "payment.captured", new byte[32], NOW);
        assertThatThrownBy(() -> jdbc.sql("update payment_webhook_events set " + set).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    /** The lock needs a transaction, as it will have in the webhook. */
    private Payment byOrderId(String orderId) {
        return transactions.execute(
                status -> payments.findForSystemByProviderOrderIdForUpdate(orderId).orElseThrow());
    }

    private static byte[] sha256(String body) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8));
    }
}
