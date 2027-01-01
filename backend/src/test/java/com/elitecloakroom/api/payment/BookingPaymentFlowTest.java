package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingExpiry;
import com.elitecloakroom.api.booking.BookingStatus;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/**
 * The whole flow with the booking addresses of part 3.3 and the fake Razorpay: create → change →
 * price → start the payment → signed webhook → CONFIRMED with the places still held; and a payment
 * that arrives after the price expired is refunded.
 */
class BookingPaymentFlowTest extends PaymentTestSupport {

    private static final LocalDate PICKUP = LocalDate.of(2027, 1, 3);
    private static final String HOSTEL = "Flow Test Hostel 9";

    @Autowired BookingExpiry expiry;

    private String token;

    // --- The booking addresses -------------------------------------------------------------------

    private HttpResponse<String> call(String method, String path, Object body) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + token)
                        .method(
                                method,
                                body == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(
                                                jsonMapper.writeValueAsString(body),
                                                StandardCharsets.UTF_8))
                        .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode ok(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return json(response);
    }

    /** A booking priced through the API: waiting for payment, with its pick-up place held. */
    private JsonNode pricedThroughTheApi() throws Exception {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("kind", "HOSTEL");
        address.put("locationId", "lpu");
        address.put("hostel", HOSTEL);
        address.put("room", "101");
        String addressId = ok(call("POST", "/api/v1/addresses", address), 201).get("id").asString();
        JsonNode draft =
                ok(
                        call(
                                "POST",
                                "/api/v1/bookings",
                                Map.of("plan", "BASIC", "locationId", "lpu")),
                        201);
        JsonNode filled =
                ok(
                        call(
                                "PATCH",
                                "/api/v1/bookings/" + draft.get("id").asString(),
                                Map.of(
                                        "version",
                                        draft.get("version").asLong(),
                                        "addOns",
                                        Map.of("cycle", 1),
                                        "pickup",
                                        Map.of(
                                                "date",
                                                PICKUP.toString(),
                                                "slotId",
                                                "morning",
                                                "addressId",
                                                addressId))),
                        200);
        return ok(
                call(
                        "POST",
                        "/api/v1/bookings/" + filled.get("id").asString() + "/quote",
                        Map.of("version", filled.get("version").asLong())),
                200);
    }

    private String startPayment(JsonNode booking) throws Exception {
        JsonNode started =
                ok(
                        call(
                                "POST",
                                "/api/v1/bookings/" + booking.get("id").asString() + "/payments",
                                null),
                        200);
        assertThat(started.get("amountPaise").asLong())
                .isEqualTo(booking.get("totalPaise").asLong());
        return started.get("orderId").asString();
    }

    private int reservedPickups() {
        return jdbc.sql(
                        "select coalesce(max(reserved), 0) from visit_slot_counters where kind ="
                                + " 'PICKUP' and visit_date = :date and slot_id = 'morning'")
                .param("date", PICKUP)
                .query(Integer.class)
                .single();
    }

    private Booking stored(JsonNode booking) {
        return bookings.findForSystemById(UUID.fromString(booking.get("id").asString()))
                .orElseThrow();
    }

    // --- Razorpay's webhook ----------------------------------------------------------------------

    private String captured(String paymentId, String orderId, long amount) {
        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("id", paymentId);
        entity.put("entity", "payment");
        entity.put("amount", amount);
        entity.put("currency", "INR");
        entity.put("status", "captured");
        entity.put("order_id", orderId);
        entity.put("method", "upi");
        entity.put("captured", true);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("entity", "event");
        event.put("account_id", "acc_TestAccount");
        event.put("event", "payment.captured");
        event.put("contains", List.of("payment"));
        event.put("payload", Map.of("payment", Map.of("entity", entity)));
        event.put("created_at", 1_798_797_600L);
        return jsonMapper.writeValueAsString(event);
    }

    private HttpResponse<String> deliver(String body) throws Exception {
        String signature =
                RazorpaySignatures.hmacHex(
                        WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8),
                        body.getBytes(StandardCharsets.UTF_8));
        return send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://127.0.0.1:"
                                                + port
                                                + "/api/v1/payments/razorpay/webhook"))
                        .header("Content-Type", "application/json")
                        .header(
                                "X-Razorpay-Event-Id",
                                "evt_"
                                        + UUID.randomUUID()
                                                .toString()
                                                .replace("-", "")
                                                .substring(0, 14))
                        .header("X-Razorpay-Signature", signature)
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)));
    }

    private List<JsonNode> refunds() {
        return RAZORPAY.received("POST", "/v1/payments/").stream()
                .map(request -> jsonMapper.readTree(request.body()))
                .toList();
    }

    // --- Tests -----------------------------------------------------------------------------------

    @Test
    void fromDraftToConfirmedThroughTheSignedWebhook(CapturedOutput output) throws Exception {
        token = accessToken(student);
        JsonNode priced = pricedThroughTheApi();
        assertThat(priced.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(85_800);
        assertThat(reservedPickups()).isEqualTo(1);

        String orderId = startPayment(priced);
        assertThat(deliver(captured("pay_FlowOk1", orderId, 85_800)).statusCode()).isEqualTo(200);

        assertThat(stored(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        // Confirming reserves nothing more and releases nothing.
        assertThat(reservedPickups()).isEqualTo(1);
        assertThat(refunds()).isEmpty();

        JsonNode view =
                ok(call("GET", "/api/v1/bookings/" + priced.get("id").asString(), null), 200);
        assertThat(view.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(view.get("confirmedAt").isNull()).isFalse();
        assertThat(view.get("payment").get("status").asString()).isEqualTo("CAPTURED");
        assertThat(view.get("payment").get("method").asString()).isEqualTo("UPI");
        assertThat(view.get("payment").get("amountPaise").asLong()).isEqualTo(85_800);
        assertThat(view.toString()).doesNotContain(orderId, "pay_FlowOk1", KEY_SECRET);

        // A confirmed booking cannot be changed, priced again or cancelled by the student here.
        long version = view.get("version").asLong();
        String path = "/api/v1/bookings/" + priced.get("id").asString();
        assertThat(
                        json(call("PATCH", path, Map.of("version", version, "draftStep", 2)))
                                .get("reason")
                                .asString())
                .isEqualTo("booking-not-editable");
        assertThat(
                        json(call("POST", path + "/cancel", Map.of("version", version)))
                                .get("reason")
                                .asString())
                .isEqualTo("booking-not-cancellable");
        assertThat(output.getAll()).doesNotContain(HOSTEL, KEY_SECRET, WEBHOOK_SECRET);
    }

    @Test
    void aPaymentAfterThePriceExpiredIsRefundedAndTakesNoPlaceBack() throws Exception {
        token = accessToken(student);
        JsonNode priced = pricedThroughTheApi();
        String orderId = startPayment(priced);

        // The price expires at 10:30; after the 15-minute grace the job moves it back to DRAFT.
        clock.advance(Duration.ofMinutes(46));
        assertThat(expiry.run().pricesExpired()).isEqualTo(1);
        assertThat(stored(priced).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(reservedPickups()).isZero();

        assertThat(deliver(captured("pay_FlowLate1", orderId, 85_800)).statusCode()).isEqualTo(200);

        assertThat(stored(priced).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(reservedPickups()).isZero();
        assertThat(refunds())
                .singleElement()
                .satisfies(
                        refund -> {
                            assertThat(refund.get("amount").asLong()).isEqualTo(85_800);
                            assertThat(refund.get("notes").get("reason").asString())
                                    .isEqualTo("booking-not-payable");
                        });
    }

    @Test
    void aPaymentWithinTheGraceIsConfirmed() throws Exception {
        token = accessToken(student);
        JsonNode priced = pricedThroughTheApi();
        String orderId = startPayment(priced);

        clock.advance(Duration.ofMinutes(40));
        assertThat(expiry.run().pricesExpired()).isZero();
        assertThat(deliver(captured("pay_FlowGrace1", orderId, 85_800)).statusCode())
                .isEqualTo(200);

        assertThat(stored(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(reservedPickups()).isEqualTo(1);
        clock.advance(Duration.ofMinutes(10));
        assertThat(expiry.run().pricesExpired()).isZero();
        assertThat(stored(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void theWebhookAndTheJobAtOnceNeverConfirmWithoutThePlaces() throws Exception {
        List<String> outcomes = new ArrayList<>();
        for (int round = 0; round < 4; round++) {
            setUpPayments();
            token = accessToken(student);
            JsonNode priced = pricedThroughTheApi();
            String orderId = startPayment(priced);
            clock.advance(Duration.ofMinutes(46));
            String body = captured("pay_FlowRace" + round, orderId, 85_800);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch go = new CountDownLatch(1);
                Future<Integer> webhook =
                        pool.submit(
                                () -> {
                                    go.await();
                                    return deliver(body).statusCode();
                                });
                Future<BookingExpiry.Result> job =
                        pool.submit(
                                () -> {
                                    go.await();
                                    return expiry.run();
                                });
                go.countDown();
                assertThat(webhook.get(30, TimeUnit.SECONDS)).isEqualTo(200);
                job.get(30, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
            // The job may have skipped the booking while the webhook held it: run it once more.
            expiry.run();

            BookingStatus status = stored(priced).getStatus();
            if (status == BookingStatus.CONFIRMED) {
                assertThat(reservedPickups()).isEqualTo(1);
                assertThat(refunds()).isEmpty();
            } else {
                assertThat(status).isEqualTo(BookingStatus.DRAFT);
                assertThat(reservedPickups()).isZero();
                assertThat(refunds()).hasSize(1);
            }
            outcomes.add(status.name());
        }
        assertThat(outcomes).hasSize(4);
    }
}
