package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.BookingStatusEvent;
import com.elitecloakroom.api.booking.BookingStatusEventRepository;
import com.elitecloakroom.api.booking.StatusActor;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** Razorpay's webhook, over real HTTP, with bodies signed like Razorpay signs them. */
class RazorpayWebhookTest extends PaymentTestSupport {

    @Autowired private BookingStatusEventRepository timeline;

    private static final String WEBHOOK = "/api/v1/payments/razorpay/webhook";

    /** Personal data that Razorpay puts in a payment; none of it may be stored or logged. */
    private static final String VPA = "asha.kumar@okaxis";

    private static final String CONTACT = "+919812345678";
    private static final String EMAIL = "asha.kumar@example.com";

    // --- Bodies ----------------------------------------------------------------------------------

    private Map<String, Object> paymentEntity(
            String paymentId, String orderId, long amount, String status) {
        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("id", paymentId);
        entity.put("entity", "payment");
        entity.put("amount", amount);
        entity.put("currency", "INR");
        entity.put("status", status);
        entity.put("order_id", orderId);
        entity.put("method", "upi");
        entity.put("amount_refunded", 0);
        entity.put("captured", status.equals("captured"));
        entity.put("vpa", VPA);
        entity.put("email", EMAIL);
        entity.put("contact", CONTACT);
        return entity;
    }

    private String event(String type, Map<String, Object> payload) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("entity", "event");
        event.put("account_id", "acc_TestAccount");
        event.put("event", type);
        event.put("contains", List.copyOf(payload.keySet()));
        event.put("payload", payload);
        event.put("created_at", 1_798_797_600L);
        return jsonMapper.writeValueAsString(event);
    }

    private String paymentEvent(String type, Map<String, Object> entity) {
        return event(type, Map.of("payment", Map.of("entity", entity)));
    }

    private String captured(String paymentId, Payment payment) {
        return paymentEvent(
                "payment.captured",
                paymentEntity(
                        paymentId,
                        payment.getProviderOrderId(),
                        payment.getAmountPaise(),
                        "captured"));
    }

    private static String sign(String body, String secret) {
        return RazorpaySignatures.hmacHex(
                secret.getBytes(StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8));
    }

    private HttpRequest.Builder webhook(String body, String eventId, String signature) {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + WEBHOOK))
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "Razorpay-Webhook/v1")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (eventId != null) {
            request.header("X-Razorpay-Event-Id", eventId);
        }
        if (signature != null) {
            request.header("X-Razorpay-Signature", signature);
        }
        return request;
    }

    private HttpResponse<String> deliver(String body, String eventId) throws Exception {
        return send(webhook(body, eventId, sign(body, WEBHOOK_SECRET)));
    }

    private static String eventId() {
        return "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
    }

    private List<Map<String, Object>> webhookEvents() {
        return jdbc.sql(
                        "select provider_event_id, event_type, outcome, processed_at"
                                + " from payment_webhook_events order by id")
                .query()
                .listOfRows();
    }

    private List<JsonNode> refundRequests() {
        return RAZORPAY.received("POST", "/v1/payments/").stream()
                .map(request -> jsonMapper.readTree(request.body()))
                .toList();
    }

    // --- Confirmation ----------------------------------------------------------------------------

    @Test
    void aSignedCaptureConfirmsTheBookingExactlyOnce(CapturedOutput output) throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_W1", payment);
        String signature = sign(body, WEBHOOK_SECRET);
        String eventId = eventId();

        HttpResponse<String> first = send(webhook(body, eventId, signature));

        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        assertThat(first.body()).isEmpty();
        Booking confirmed = reload(booking);
        assertThat(confirmed.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(confirmed.getConfirmedAt()).isEqualTo(clock.instant());
        // The timeline (D2) has the confirmation, by the webhook, written with it.
        assertThat(timeline.findForSystemByBookingId(booking.getId()))
                .extracting(
                        BookingStatusEvent::getFromStatus,
                        BookingStatusEvent::getToStatus,
                        BookingStatusEvent::getActor)
                .containsExactly(
                        tuple(null, BookingStatus.DRAFT, StatusActor.STUDENT),
                        tuple(
                                BookingStatus.DRAFT,
                                BookingStatus.AWAITING_PAYMENT,
                                StatusActor.SYSTEM),
                        tuple(
                                BookingStatus.AWAITING_PAYMENT,
                                BookingStatus.CONFIRMED,
                                StatusActor.WEBHOOK));
        Payment stored = reload(payment);
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(stored.getProviderPaymentId()).isEqualTo("pay_W1");
        assertThat(stored.getMethod()).isEqualTo(PaymentMethod.UPI);
        assertThat(stored.getCapturedAt()).isEqualTo(clock.instant());
        assertThat(webhookEvents())
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("provider_event_id")).isEqualTo(eventId);
                            assertThat(row.get("event_type")).isEqualTo("payment.captured");
                            assertThat(row.get("outcome")).isEqualTo("PROCESSED");
                        });
        assertThat(auditTypes()).containsExactly("PAYMENT_CAPTURED", "BOOKING_CONFIRMED");
        assertThat(audit("BOOKING_CONFIRMED").getFirst().get("user_id")).isEqualTo(student.getId());

        // The same event again (Razorpay retries): nothing more happens.
        HttpResponse<String> again = send(webhook(body, eventId, signature));
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(webhookEvents()).hasSize(1);
        assertThat(auditTypes()).containsExactly("PAYMENT_CAPTURED", "BOOKING_CONFIRMED");
        assertThat(timeline.findForSystemByBookingId(booking.getId())).hasSize(3);

        // order.paid for the same payment, with its own event id: noted, nothing changes.
        String orderPaid =
                event(
                        "order.paid",
                        Map.of(
                                "payment",
                                Map.of(
                                        "entity",
                                        paymentEntity(
                                                "pay_W1",
                                                payment.getProviderOrderId(),
                                                85_800,
                                                "captured")),
                                "order",
                                Map.of(
                                        "entity",
                                        Map.of(
                                                "id",
                                                payment.getProviderOrderId(),
                                                "amount",
                                                85_800,
                                                "status",
                                                "paid"))));
        assertThat(deliver(orderPaid, eventId()).statusCode()).isEqualTo(200);
        assertThat(webhookEvents())
                .extracting(row -> row.get("outcome"))
                .containsExactly("PROCESSED", "IGNORED");
        assertThat(auditTypes()).containsExactly("PAYMENT_CAPTURED", "BOOKING_CONFIRMED");
        assertThat(RAZORPAY.received()).isEmpty();

        assertNothingPersonalKept(output, signature, body);
    }

    @Test
    void orderPaidAloneConfirmsToo() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body =
                event(
                        "order.paid",
                        Map.of(
                                "payment",
                                Map.of(
                                        "entity",
                                        paymentEntity(
                                                "pay_W2",
                                                payment.getProviderOrderId(),
                                                85_800,
                                                "captured"))));

        assertThat(deliver(body, eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void worksWhileOnlinePaymentIsOff() throws Exception {
        // A payment made before the switch went off must still be confirmed or refunded.
        Mockito.when(onOff.isOn()).thenReturn(false);
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);

        assertThat(deliver(captured("pay_W3", payment), eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void anAccessTokenIsIgnoredAndAWebsiteIsRefused() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_W4", payment);

        HttpResponse<String> withToken =
                send(
                        webhook(body, eventId(), sign(body, WEBHOOK_SECRET))
                                .header("Authorization", "Bearer not-a-token"));
        assertThat(withToken.statusCode()).isEqualTo(200);

        HttpResponse<String> fromWebsite =
                send(
                        webhook(body, eventId(), sign(body, WEBHOOK_SECRET))
                                .header("Origin", "https://www.example.com"));
        assertThat(fromWebsite.statusCode()).isEqualTo(403);
        assertThat(fromWebsite.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(webhookEvents()).hasSize(1);
    }

    // --- Refused webhooks ------------------------------------------------------------------------

    @Test
    void aBadOrMissingSignatureChangesNothingAndIsAudited(CapturedOutput output) throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_W5", payment);
        String good = sign(body, WEBHOOK_SECRET);
        String tampered = body.replace("85800", "100");

        List<HttpResponse<String>> refused = new ArrayList<>();
        // The body was changed after signing.
        refused.add(send(webhook(tampered, eventId(), good)));
        // Signed with another secret.
        refused.add(send(webhook(body, eventId(), sign(body, "another-webhook-secret-0"))));
        // No signature, an empty one, a badly formed one.
        refused.add(send(webhook(body, eventId(), null)));
        refused.add(send(webhook(body, eventId(), "")));
        refused.add(send(webhook(body, eventId(), "zz" + good.substring(2))));
        // Two signature headers.
        refused.add(send(webhook(body, eventId(), good).header("X-Razorpay-Signature", good)));
        // A good signature but no event id.
        refused.add(send(webhook(body, null, good)));

        for (HttpResponse<String> response : refused) {
            JsonNode problem = assertProblem(response, 400, null);
            assertThat(problem.get("detail").asString()).isEqualTo("The request is not valid.");
        }
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.CREATED);
        assertThat(webhookEvents()).isEmpty();
        List<Map<String, Object>> rejected = audit("WEBHOOK_REJECTED");
        assertThat(rejected).hasSize(7);
        assertThat(rejected)
                .extracting(
                        row ->
                                jsonMapper
                                        .readTree(row.get("detail").toString())
                                        .get("reason")
                                        .asString())
                .containsExactly(
                        "bad-signature",
                        "bad-signature",
                        "missing-signature",
                        "bad-signature",
                        "bad-signature",
                        "missing-signature",
                        "bad-event-id");
        assertThat(auditTypes()).containsOnly("WEBHOOK_REJECTED");
        assertNothingPersonalKept(output, good, body);
    }

    @Test
    void theSignatureCoversTheExactBytes() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_W6", payment);
        // The same JSON with other spaces is another body, and its signature does not match.
        String reformatted =
                jsonMapper
                        .writerWithDefaultPrettyPrinter()
                        .writeValueAsString(jsonMapper.readTree(body));

        HttpResponse<String> response =
                send(webhook(reformatted, eventId(), sign(body, WEBHOOK_SECRET)));

        assertProblem(response, 400, null);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
    }

    // --- Refunds instead of confirmation ---------------------------------------------------------

    @Test
    void anAmountThatIsNotTheOrdersIsRefundedNotConfirmed() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body =
                paymentEvent(
                        "payment.captured",
                        paymentEntity("pay_W7", payment.getProviderOrderId(), 100, "captured"));

        assertThat(deliver(body, eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.CREATED);
        assertThat(refundRequests())
                .singleElement()
                .satisfies(
                        refund -> {
                            assertThat(refund.get("amount").asLong()).isEqualTo(100);
                            assertThat(refund.get("notes").get("reason").asString())
                                    .isEqualTo("amount-mismatch");
                        });
        assertThat(
                        RAZORPAY.received("POST", "/v1/payments/pay_W7/refund")
                                .getFirst()
                                .header("X-Refund-Idempotency"))
                .isEqualTo("ecr-refund-pay_W7-100");
        assertThat(auditTypes()).containsExactly("PAYMENT_REFUNDED");
        assertThat(webhookEvents().getFirst().get("outcome")).isEqualTo("PROCESSED");
    }

    @Test
    void aBookingPricedAgainAfterTheOrderIsRefunded() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment old = order(booking, 50_000);

        assertThat(deliver(captured("pay_W8", old), eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(old).getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(refundRequests())
                .singleElement()
                .satisfies(
                        refund -> {
                            assertThat(refund.get("amount").asLong()).isEqualTo(50_000);
                            assertThat(refund.get("notes").get("reason").asString())
                                    .isEqualTo("total-changed");
                        });
        assertThat(auditTypes()).containsExactly("PAYMENT_CAPTURED", "PAYMENT_REFUNDED");
    }

    @Test
    void aPaymentForAnExpiredBookingIsRefunded() throws Exception {
        Booking booking = BookingRows.awaitingPayment(student, clock.instant());
        Payment payment = order(bookings.save(booking), 85_800);
        booking = reload(booking);
        booking.moveTo(BookingStatus.EXPIRED, StatusActor.SYSTEM, clock.instant());
        booking = bookings.save(booking);

        assertThat(deliver(captured("pay_W9", payment), eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(refundRequests())
                .singleElement()
                .satisfies(
                        refund -> {
                            assertThat(refund.get("amount").asLong()).isEqualTo(85_800);
                            assertThat(refund.get("notes").get("reason").asString())
                                    .isEqualTo("booking-not-payable");
                        });
        assertThat(auditTypes()).doesNotContain("BOOKING_CONFIRMED");
    }

    @Test
    void aSecondPaymentOfAConfirmedBookingIsRefunded() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment first = order(booking, 85_800);
        Payment second = order(booking, 85_800);
        assertThat(deliver(captured("pay_WA", first), eventId()).statusCode()).isEqualTo(200);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);

        // Another order of the same booking was paid too.
        assertThat(deliver(captured("pay_WB", second), eventId()).statusCode()).isEqualTo(200);
        // And a second payment of the first order.
        assertThat(deliver(captured("pay_WC", first), eventId()).statusCode()).isEqualTo(200);

        assertThat(refundRequests())
                .hasSize(2)
                .allSatisfy(
                        refund ->
                                assertThat(refund.get("notes").get("reason").asString())
                                        .isEqualTo("duplicate-payment"));
        assertThat(RAZORPAY.received("POST", "/v1/payments/pay_WB/refund")).hasSize(1);
        assertThat(RAZORPAY.received("POST", "/v1/payments/pay_WC/refund")).hasSize(1);
        assertThat(reload(first).getProviderPaymentId()).isEqualTo("pay_WA");
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(audit("BOOKING_CONFIRMED")).hasSize(1);
    }

    @Test
    void aFailedRefundRollsBackSoThatRazorpaySendsItAgain(CapturedOutput output) throws Exception {
        Booking booking = BookingRows.awaitingPayment(student, clock.instant());
        booking.cancel("test", StatusActor.SYSTEM, clock.instant());
        booking = bookings.save(booking);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_WD", payment);
        String eventId = eventId();
        RAZORPAY.failWith(502);

        HttpResponse<String> failed = deliver(body, eventId);

        assertProblem(failed, 500, null);
        assertThat(webhookEvents()).isEmpty();
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.CREATED);
        assertThat(auditTypes()).isEmpty();
        assertThat(output.getAll()).doesNotContain("leaky-detail", CONTACT);

        RAZORPAY.reset();
        HttpResponse<String> retried = deliver(body, eventId);

        assertThat(retried.statusCode()).isEqualTo(200);
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(refundRequests()).hasSize(1);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CANCELLED);
    }

    // --- Other events ----------------------------------------------------------------------------

    @Test
    void anAuthorisedPaymentConfirmsNothing() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body =
                paymentEvent(
                        "payment.authorized",
                        paymentEntity(
                                "pay_WE", payment.getProviderOrderId(), 85_800, "authorized"));

        assertThat(deliver(body, eventId()).statusCode()).isEqualTo(200);

        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);

        // Then the capture, which confirms.
        assertThat(deliver(captured("pay_WE", payment), eventId()).statusCode()).isEqualTo(200);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void aFailedPaymentKeepsAShortReasonWithoutNumbers() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        Map<String, Object> entity =
                paymentEntity("pay_WF", payment.getProviderOrderId(), 85_800, "failed");
        entity.put("error_code", "BAD_REQUEST_ERROR");
        entity.put("error_reason", "payment_failed card 4111111111111111");
        entity.put("error_description", "Payment failed for " + CONTACT);

        assertThat(deliver(paymentEvent("payment.failed", entity), eventId()).statusCode())
                .isEqualTo(200);

        Payment failed = reload(payment);
        assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.getFailureReason()).isEqualTo("payment_failed card");
        assertThat(failed.getProviderPaymentId()).isEqualTo("pay_WF");
        assertThat(auditTypes()).containsExactly("PAYMENT_FAILED");
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(everythingStored()).doesNotContain("4111", CONTACT);

        // The student tries again with the same order, and it works.
        assertThat(deliver(captured("pay_WG", payment), eventId()).statusCode()).isEqualTo(200);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(reload(payment).getFailureReason()).isNull();
    }

    @Test
    void aProcessedRefundIsRecorded() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        assertThat(deliver(captured("pay_WH", payment), eventId()).statusCode()).isEqualTo(200);

        Map<String, Object> entity =
                paymentEntity("pay_WH", payment.getProviderOrderId(), 85_800, "captured");
        entity.put("amount_refunded", 30_000);
        String partial =
                event(
                        "refund.processed",
                        Map.of(
                                "refund",
                                Map.of(
                                        "entity",
                                        Map.of(
                                                "id", "rfnd_W1",
                                                "payment_id", "pay_WH",
                                                "amount", 30_000,
                                                "status", "processed")),
                                "payment",
                                Map.of("entity", entity)));
        assertThat(deliver(partial, eventId()).statusCode()).isEqualTo(200);
        assertThat(reload(payment).getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(reload(payment).getRefundedPaise()).isEqualTo(30_000);

        // The rest, without the payment entity: added to what was refunded before.
        String rest =
                event(
                        "refund.processed",
                        Map.of(
                                "refund",
                                Map.of(
                                        "entity",
                                        Map.of(
                                                "id", "rfnd_W2",
                                                "payment_id", "pay_WH",
                                                "amount", 55_800,
                                                "status", "processed"))));
        assertThat(deliver(rest, eventId()).statusCode()).isEqualTo(200);
        Payment refunded = reload(payment);
        assertThat(refunded.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(refunded.getRefundedPaise()).isEqualTo(85_800);
        assertThat(audit("PAYMENT_REFUNDED")).hasSize(2);
    }

    @Test
    void unknownEventsAndBrokenBodiesAreAnsweredButIgnored() throws Exception {
        Booking booking = awaitingPayment(student);
        order(booking, 85_800);

        assertThat(deliver(event("invoice.paid", Map.of()), eventId()).statusCode()).isEqualTo(200);
        assertThat(deliver("{not json", eventId()).statusCode()).isEqualTo(200);
        assertThat(
                        deliver(
                                        paymentEvent(
                                                "payment.captured",
                                                Map.of("id", "not-a-payment-id")),
                                        eventId())
                                .statusCode())
                .isEqualTo(200);
        assertThat(
                        deliver(
                                        captured(
                                                "pay_WI",
                                                new Payment(
                                                        booking.getId(),
                                                        "order_NotOurs1",
                                                        85_800,
                                                        clock.instant())),
                                        eventId())
                                .statusCode())
                .isEqualTo(200);

        assertThat(webhookEvents())
                .extracting(row -> row.get("event_type") + " " + row.get("outcome"))
                .containsExactly(
                        "invoice.paid IGNORED",
                        "unknown FAILED",
                        "payment.captured FAILED",
                        "payment.captured IGNORED");
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(RAZORPAY.received()).isEmpty();
    }

    // --- At the same time ------------------------------------------------------------------------

    @Test
    void copiesOfOneEventAtTheSameTimeConfirmOnce() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String body = captured("pay_WJ", payment);
        String eventId = eventId();

        List<Integer> statuses = together(8, i -> deliver(body, eventId).statusCode());

        assertThat(statuses).containsOnly(200);
        assertThat(webhookEvents()).hasSize(1);
        assertThat(audit("BOOKING_CONFIRMED")).hasSize(1);
        assertThat(audit("PAYMENT_CAPTURED")).hasSize(1);
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void capturedAndOrderPaidAtTheSameTimeConfirmOnce() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String captured = captured("pay_WK", payment);
        String orderPaid =
                event(
                        "order.paid",
                        Map.of(
                                "payment",
                                Map.of(
                                        "entity",
                                        paymentEntity(
                                                "pay_WK",
                                                payment.getProviderOrderId(),
                                                85_800,
                                                "captured"))));

        List<Integer> statuses =
                together(
                        8, i -> deliver(i % 2 == 0 ? captured : orderPaid, eventId()).statusCode());

        assertThat(statuses).containsOnly(200);
        assertThat(webhookEvents()).hasSize(8);
        assertThat(audit("BOOKING_CONFIRMED")).hasSize(1);
        assertThat(RAZORPAY.received()).isEmpty();
    }

    private interface Call {
        Integer run(int index) throws Exception;
    }

    private static List<Integer> together(int threads, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                Callable<Integer> task =
                        () -> {
                            ready.countDown();
                            go.await();
                            return call.run(index);
                        };
                results.add(pool.submit(task));
            }
            ready.await();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertNothingPersonalKept(CapturedOutput output, String signature, String body) {
        String stored = everythingStored();
        String log = output.getAll();
        for (String secret :
                List.of(KEY_SECRET, WEBHOOK_SECRET, signature, body, VPA, CONTACT, EMAIL)) {
            assertThat(stored).doesNotContain(secret);
            assertThat(log).doesNotContain(secret);
        }
    }
}
