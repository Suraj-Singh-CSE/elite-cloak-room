package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingApiTestSupport;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.payment.FakeRazorpay;
import com.elitecloakroom.api.payment.PaymentSwitch;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.web.ClientIp;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.DataType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/**
 * The booking and payment system of Phase 3 attacked like a tester would (part 3.8), over real
 * HTTP, against a real PostgreSQL and Redis and the fake Razorpay of the payment tests, with the
 * limits of production. Each test is named after an attack and checks the defence end to end. The
 * detailed tests of each part are in {@code BookingEndpointsTest}, {@code AddressEndpointsTest},
 * {@code AvailabilityEndpointTest}, {@code PaymentEndpointsTest}, {@code RazorpayWebhookTest} and
 * {@code BookingPaymentFlowTest}; this class is the list of attacks that docs/security.md ("Booking
 * and payment attack scenarios") points to.
 *
 * <p>The clock says 1 January 2027, 15:30 in India, so the first free pick-up date is 3 January.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "WEB_ORIGIN=https://www.example.com",
            // The limits of production, written out so that a change of application.yaml shows.
            "app.booking.writes-per-user-per-minute=60",
            "app.booking.reads-per-user-per-minute=120",
            "app.booking.availability-per-user-per-minute=120",
            "app.payments.start-per-user=20",
            "app.payments.verify-per-user=30",
            "app.payments.webhook-per-ip-per-minute=600"
        })
@Import(TestClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class BookingAttackScenariosTest extends BookingApiTestSupport {

    // Made at run time, so nothing in the repository looks like a key.
    private static final String KEY_ID = "rzp_test_" + "A".repeat(14);
    private static final String KEY_SECRET = "ATTACKKEYSECRET" + "k".repeat(12);
    private static final String WEBHOOK_SECRET = "ATTACKHOOKSECRET" + "w".repeat(18);

    private static final FakeRazorpay RAZORPAY = new FakeRazorpay();

    private static final String WEBHOOK = "/api/v1/payments/razorpay/webhook";

    /** The Basic plan (₹559) with one cycle (₹299), as the server prices it. */
    private static final long BASIC_WITH_CYCLE = 85_800;

    /** Personal data the payer's bank gives Razorpay: never stored, logged or answered. */
    private static final String PAYER_EMAIL = "payer.secret@example.in";

    private static final String PAYER_CONTACT = "+919812345678";
    private static final String PAYER_VPA = "payer.secret@okbank";

    private static final Pattern REQUEST_ID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    @DynamicPropertySource
    static void razorpay(DynamicPropertyRegistry registry) {
        registry.add("RAZORPAY_KEY_ID", () -> KEY_ID);
        registry.add("RAZORPAY_KEY_SECRET", () -> KEY_SECRET);
        registry.add("RAZORPAY_WEBHOOK_SECRET", () -> WEBHOOK_SECRET);
        registry.add("app.payments.razorpay.base-url", RAZORPAY::baseUrl);
    }

    @AfterAll
    static void stopRazorpay() {
        RAZORPAY.reset();
    }

    @MockitoBean private PaymentSwitch onlinePayment;
    @Autowired private RateLimiter rateLimiter;

    @BeforeEach
    void switchPaymentsOn() {
        RAZORPAY.reset();
        Mockito.when(onlinePayment.isOn()).thenReturn(true);
    }

    // =========================================================================================
    // IDOR: another student's ids
    // =========================================================================================

    @Test
    void idorEveryBookingAddressAndPaymentAddressAnswersAnotherStudentsIdsLikeRandomOnes()
            throws Exception {
        // A: a saved address and a booking that waits for payment, with an order.
        JsonNode mine = pricedWithCycle(token);
        UUID myAddress = UUID.fromString(mine.get("pickup").get("addressId").asString());
        String myOrder = startPayment(mine, token).get("orderId").asString();
        int ordersBefore = orders().size();

        UserAccount intruder = otherStudent();
        String theirToken = accessToken(intruder);
        JsonNode theirDraft = draftWithPickup(FIRST_FREE, "midday", theirToken);
        UUID theirAddress = UUID.fromString(theirDraft.get("pickup").get("addressId").asString());

        String mineId = id(mine);
        String randomId = UUID.randomUUID().toString();
        Map<String, Object> versioned = Map.of("version", version(mine), "draftStep", 3);
        String validCheckout =
                jsonMapper.writeValueAsString(
                        checkout(
                                myOrder,
                                "pay_Intruder1",
                                checkoutSignature(myOrder, "pay_Intruder1")));

        for (String[] request :
                new String[][] {
                    {"GET", "/api/v1/bookings/%s", null},
                    {"PATCH", "/api/v1/bookings/%s", jsonMapper.writeValueAsString(versioned)},
                    {"POST", "/api/v1/bookings/%s/quote", jsonMapper.writeValueAsString(versioned)},
                    {
                        "POST",
                        "/api/v1/bookings/%s/cancel",
                        jsonMapper.writeValueAsString(versioned)
                    },
                    {"POST", "/api/v1/bookings/%s/payments", null},
                    {"POST", "/api/v1/bookings/%s/payments/verify", validCheckout},
                    {"GET", "/api/v1/bookings?before=%s", null},
                    {
                        "PATCH",
                        "/api/v1/addresses/%s",
                        jsonMapper.writeValueAsString(hostelAddress())
                    },
                    {"DELETE", "/api/v1/addresses/%s", null}
                }) {
            boolean address = request[1].startsWith("/api/v1/addresses");
            String theirs = request[1].formatted(address ? myAddress : mineId);
            String missing = request[1].formatted(randomId);
            HttpResponse<String> attack = call(request[0], theirs, request[2], theirToken);
            HttpResponse<String> random = call(request[0], missing, request[2], theirToken);
            assertThat(attack.statusCode())
                    .as(request[0] + " " + request[1])
                    .isIn(400, 404)
                    .isEqualTo(random.statusCode());
            assertThat(normalised(attack))
                    .as(request[0] + " " + request[1])
                    .isEqualTo(normalised(random));
            assertThat(attack.body())
                    .doesNotContain(mineId, myAddress.toString(), myOrder, HOSTEL, ROOM);
        }

        // My address in their booking, for a pick-up and for a return: like a missing one.
        for (String field : List.of("pickup", "return")) {
            HttpResponse<String> attack =
                    patch(
                            theirDraft,
                            Map.of(field, visit(FIRST_FREE, "morning", myAddress)),
                            theirToken);
            HttpResponse<String> random =
                    patch(
                            theirDraft,
                            Map.of(field, visit(FIRST_FREE, "morning", UUID.randomUUID())),
                            theirToken);
            assertProblem(attack, 404, "address-not-found");
            assertThat(normalised(attack)).isEqualTo(normalised(random));
            assertThat(attack.body()).doesNotContain(HOSTEL, ROOM, myAddress.toString());
        }

        // Their own lists show nothing of mine.
        String theirList = ok(call("GET", "/api/v1/bookings", null, theirToken), 200).toString();
        String theirAddresses =
                ok(call("GET", "/api/v1/addresses", null, theirToken), 200).toString();
        assertThat(theirList).doesNotContain(mineId).contains(id(theirDraft));
        assertThat(theirAddresses)
                .doesNotContain(myAddress.toString())
                .contains(theirAddress.toString());

        // Nothing of mine changed: no new version, no order made for them, my address still mine.
        Booking stored = reload(mine);
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(stored.getVersion()).isEqualTo(version(mine));
        assertThat(orders()).hasSize(ordersBefore);
        assertThat(
                        jdbc.sql(
                                        "select count(*) from payments where booking_id = :id"
                                                + " and provider_payment_id is null")
                                .param("id", UUID.fromString(mineId))
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
        assertThat(ok(call("GET", "/api/v1/addresses", null, token), 200).toString())
                .contains(myAddress.toString(), HOSTEL);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
    }

    @Test
    void idorACheckoutAnswerForAnotherStudentsOrderIsRefusedOnMyOwnBooking() throws Exception {
        JsonNode theirs = pricedWithCycle(token);
        String theirOrder = startPayment(theirs, token).get("orderId").asString();

        String intruder = accessToken(otherStudent());
        JsonNode mine = pricedWithCycle(intruder);
        startPayment(mine, intruder);

        // Even with a signature that is right for that order (which the intruder cannot make).
        HttpResponse<String> attack =
                verify(
                        mine,
                        theirOrder,
                        "pay_Intruder2",
                        checkoutSignature(theirOrder, "pay_Intruder2"),
                        intruder);
        HttpResponse<String> random =
                verify(
                        mine,
                        "order_Unknown1",
                        "pay_Intruder2",
                        checkoutSignature("order_Unknown1", "pay_Intruder2"),
                        intruder);
        assertProblem(attack, 400, "payment-not-verified");
        assertThat(normalised(attack)).isEqualTo(normalised(random));
        assertThat(
                        jdbc.sql(
                                        "select count(*) from payments where provider_payment_id is not null")
                                .query(Integer.class)
                                .single())
                .isZero();
        assertThat(auditDetails("WEBHOOK_REJECTED"))
                .hasSize(2)
                .allSatisfy(
                        detail -> {
                            assertThat(detail.get("source").asString()).isEqualTo("checkout");
                            assertThat(detail.get("reason").asString()).isEqualTo("unknown-order");
                        });
    }

    // =========================================================================================
    // Price tampering and mass assignment
    // =========================================================================================

    @Test
    void priceTamperingExtraFieldsInEveryBodyAreIgnored() throws Exception {
        UUID address = saveAddress(token);
        Map<String, Object> forged = new LinkedHashMap<>();
        forged.put("totalPaise", 100);
        forged.put("subtotalPaise", 100);
        forged.put("discountPaise", 85_700);
        forged.put("priceLines", List.of(Map.of("kind", "PLAN", "amountPaise", 100)));
        forged.put("status", "CONFIRMED");
        forged.put("userId", UUID.randomUUID().toString());
        forged.put("reference", "ECR-AAAAAAAA");
        forged.put("confirmedAt", "2027-01-01T10:00:00Z");
        forged.put("storageDays", 365);
        forged.put("unitPrice", 1);
        forged.put("unitPricePaise", 1);
        forged.put("currency", "USD");
        forged.put("quoteExpiresAt", "2030-01-01T00:00:00Z");
        forged.put("settingsVersion", "b".repeat(64));
        forged.put("id", UUID.randomUUID().toString());

        Map<String, Object> create = new LinkedHashMap<>(forged);
        create.put("plan", "BASIC");
        create.put("locationId", "lpu");
        JsonNode draft = ok(call("POST", "/api/v1/bookings", create), 201);
        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        assertThat(draft.get("reference").asString()).isNotEqualTo("ECR-AAAAAAAA");
        assertThat(draft.get("storageDays").asInt()).isEqualTo(60);
        assertThat(draft.get("totalPaise").isNull()).isTrue();
        assertThat(draft.get("priceLines")).isEmpty();

        Map<String, Object> change = new LinkedHashMap<>(forged);
        change.put("addOns", Map.of("cycle", 1));
        change.put("pickup", visit(FIRST_FREE, "morning", address));
        change.put("items", List.of(Map.of("itemId", "cycle", "quantity", 1, "unitPricePaise", 1)));
        JsonNode filled = ok(patch(draft, change), 200);
        assertThat(filled.get("status").asString()).isEqualTo("DRAFT");
        assertThat(filled.get("totalPaise").isNull()).isTrue();

        Map<String, Object> quote = new LinkedHashMap<>(forged);
        quote.put("version", version(filled));
        JsonNode priced = ok(call("POST", "/api/v1/bookings/" + id(filled) + "/quote", quote), 200);
        assertThat(priced.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(BASIC_WITH_CYCLE);
        assertThat(priced.get("discountPaise").asLong()).isZero();
        assertThat(priced.get("currency").asString()).isEqualTo("INR");
        long linesTotal = 0;
        for (JsonNode line : priced.get("priceLines")) {
            linesTotal += line.get("amountPaise").asLong();
        }
        assertThat(linesTotal).isEqualTo(BASIC_WITH_CYCLE);

        // The start of a payment takes no body at all; an amount in one is ignored.
        Map<String, Object> pay = new LinkedHashMap<>(forged);
        pay.put("amount", 100);
        pay.put("amountPaise", 100);
        JsonNode started =
                ok(call("POST", "/api/v1/bookings/" + id(priced) + "/payments", pay), 200);
        assertThat(started.get("amountPaise").asLong()).isEqualTo(BASIC_WITH_CYCLE);
        assertThat(started.get("currency").asString()).isEqualTo("INR");
        assertThat(orders())
                .singleElement()
                .satisfies(
                        order -> {
                            JsonNode body = jsonMapper.readTree(order.body());
                            assertThat(body.get("amount").asLong()).isEqualTo(BASIC_WITH_CYCLE);
                            assertThat(body.get("currency").asString()).isEqualTo("INR");
                        });

        Booking stored = reload(priced);
        assertThat(stored.getUserId()).isEqualTo(student.getId());
        assertThat(stored.getTotalPaise()).isEqualTo(BASIC_WITH_CYCLE);
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(stored.getConfirmedAt()).isNull();
        assertThat(stored.getReference()).isEqualTo(draft.get("reference").asString());
        assertThat(stored.getSettingsVersion()).isNotEqualTo("b".repeat(64));
        // The items keep the prices of settings.json, not the one sent.
        assertThat(
                        jdbc.sql(
                                        "select unit_price_paise from booking_items where booking_id"
                                                + " = :id and item_id = 'cycle'")
                                .param("id", stored.getId())
                                .query(Long.class)
                                .single())
                .isEqualTo(29_900);
    }

    @Test
    void priceTamperingBadQuantitiesUnknownItemsAndExtraWeeksAreRefused() throws Exception {
        JsonNode draft = draftWithPickup(FIRST_FREE, "morning");
        List<String> badAddOns =
                List.of(
                        "{\"cycle\": -1}",
                        "{\"cycle\": 21}",
                        "{\"cycle\": 2147483647}",
                        "{\"cycle\": 2147483648}",
                        "{\"cycle\": 99999999999999999999}",
                        "{\"cycle\": 1.5}",
                        "{\"cycle\": 1e3}",
                        "{\"cycle\": \"2\"}",
                        "{\"cycle\": true}",
                        "{\"cycle\": null}",
                        "{\"cycle\": [1]}",
                        "{\"gold-bar\": 1}",
                        "{\"mattress\": 1}",
                        "{\"cycle'; drop table bookings; --\": 1}",
                        "[\"cycle\"]");
        for (String addOns : badAddOns) {
            String body = "{\"version\": " + version(draft) + ", \"addOns\": " + addOns + "}";
            HttpResponse<String> answer = call("PATCH", "/api/v1/bookings/" + id(draft), body);
            assertThat(answer.statusCode()).as(addOns + " " + answer.body()).isEqualTo(400);
        }
        List<String> badWeeks = List.of("-1", "17", "1.5", "2147483648", "\"3\"", "1e1");
        for (String weeks : badWeeks) {
            String body =
                    "{\"version\": "
                            + version(draft)
                            + ", \"return\": {\"decideLater\": true, \"extraWeeks\": "
                            + weeks
                            + "}}";
            HttpResponse<String> answer = call("PATCH", "/api/v1/bookings/" + id(draft), body);
            assertThat(answer.statusCode()).as(weeks + " " + answer.body()).isEqualTo(400);
        }
        for (String version : List.of("1.5", "\"1\"", "-1", "99999999999999999999")) {
            HttpResponse<String> answer =
                    call(
                            "PATCH",
                            "/api/v1/bookings/" + id(draft),
                            "{\"version\": " + version + "}");
            assertThat(answer.statusCode()).as(version + " " + answer.body()).isIn(400, 409);
        }

        // Nothing was changed by any of them.
        Booking stored = reload(draft);
        assertThat(stored.getVersion()).isEqualTo(version(draft));
        assertThat(stored.getExtraWeeks()).isZero();
        assertThat(ok(call("GET", "/api/v1/bookings/" + id(draft), null), 200).get("addOns"))
                .isEmpty();
        assertThat(jdbc.sql("select count(*) from bookings").query(Integer.class).single())
                .isEqualTo(1);

        // The same whole numbers within the bounds are accepted, and priced by the server.
        JsonNode chosen =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "addOns",
                                        Map.of("cycle", 20),
                                        "return",
                                        Map.of("decideLater", true, "extraWeeks", 16))),
                        200);
        JsonNode priced = ok(quote(chosen), 200);
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(55_900 + 20 * 29_900 + 16 * 14_900);
    }

    // =========================================================================================
    // Payment forgery
    // =========================================================================================

    @Test
    void paymentForgeryForgedMissingOrTamperedWebhookSignaturesConfirmNothing() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        String body = captured("pay_Forged1", order, BASIC_WITH_CYCLE);
        String tampered = body.replace("\"amount\":" + BASIC_WITH_CYCLE, "\"amount\":100");
        assertThat(tampered).isNotEqualTo(body);

        List<HttpResponse<String>> refused = new ArrayList<>();
        refused.add(webhook(body, eventId(), null));
        refused.add(webhook(body, eventId(), ""));
        refused.add(webhook(body, eventId(), "0".repeat(64)));
        refused.add(webhook(body, eventId(), hmac(KEY_SECRET, body)));
        refused.add(webhook(body, eventId(), hmac(WEBHOOK_SECRET, body).substring(0, 63)));
        refused.add(webhook(body, eventId(), hmac(WEBHOOK_SECRET, body + " ")));
        refused.add(webhook(tampered, eventId(), hmac(WEBHOOK_SECRET, body)));
        refused.add(webhook(body + "\n", eventId(), hmac(WEBHOOK_SECRET, body)));
        refused.add(webhook(body, "evt_'; drop table payments; --", hmac(WEBHOOK_SECRET, body)));
        refused.add(
                send(
                        HttpRequest.newBuilder(uri(WEBHOOK))
                                .header("Content-Type", "application/json")
                                .header("X-Razorpay-Event-Id", eventId())
                                .header("X-Razorpay-Signature", hmac(WEBHOOK_SECRET, body))
                                .header("X-Razorpay-Signature", hmac(WEBHOOK_SECRET, body))
                                .POST(HttpRequest.BodyPublishers.ofString(body))));
        for (HttpResponse<String> answer : refused) {
            assertProblem(answer, 400, null);
            assertThat(answer.body()).doesNotContain(order, "pay_Forged1", WEBHOOK_SECRET);
        }
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(count("payment_webhook_events")).isZero();
        assertThat(paymentStatus(priced)).isEqualTo("CREATED");
        assertThat(auditDetails("WEBHOOK_REJECTED"))
                .hasSize(refused.size())
                .allSatisfy(
                        detail -> assertThat(detail.get("source").asString()).isEqualTo("webhook"));
        assertThat(auditTypes()).doesNotContain("PAYMENT_CAPTURED", "BOOKING_CONFIRMED");
        assertThat(refunds()).isEmpty();
    }

    @Test
    void paymentForgeryAReplayedEventDoesNothingAgain() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        String body = captured("pay_Replay1", order, BASIC_WITH_CYCLE);
        String event = eventId();
        assertThat(webhook(body, event, hmac(WEBHOOK_SECRET, body)).statusCode()).isEqualTo(200);
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);

        // The same event again, and the same signed body under new event ids (the id is a header,
        // which the signature does not cover).
        assertThat(webhook(body, event, hmac(WEBHOOK_SECRET, body)).statusCode()).isEqualTo(200);
        for (int i = 0; i < 3; i++) {
            assertThat(deliver(body).statusCode()).isEqualTo(200);
        }
        // An old signed failure of the same payment, replayed afterwards.
        String failed =
                paymentEvent(
                        "payment.failed", "pay_Replay1", order, BASIC_WITH_CYCLE, "INR", "failed");
        assertThat(deliver(failed).statusCode()).isEqualTo(200);

        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(paymentStatus(priced)).isEqualTo("CAPTURED");
        assertThat(auditTypes().stream().filter("BOOKING_CONFIRMED"::equals)).hasSize(1);
        assertThat(auditTypes().stream().filter("PAYMENT_CAPTURED"::equals)).hasSize(1);
        assertThat(refunds()).isEmpty();
        assertThat(count("payment_webhook_events")).isEqualTo(5);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
    }

    @Test
    void paymentForgeryASignedEventForAnotherBookingsOrderConfirmsOnlyThatBooking()
            throws Exception {
        JsonNode mine = pricedWithCycle(token);
        startPayment(mine, token);
        String other = accessToken(otherStudent());
        JsonNode theirs = pricedWithCycle(other);
        String theirOrder = startPayment(theirs, other).get("orderId").asString();

        // A genuine event for their order confirms theirs, never mine.
        assertThat(deliver(captured("pay_Theirs1", theirOrder, BASIC_WITH_CYCLE)).statusCode())
                .isEqualTo(200);
        assertThat(reload(theirs).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(reload(mine).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);

        // An order id that is not ours at all: ignored.
        assertThat(
                        deliver(captured("pay_NotOurs1", "order_NotOurs1", BASIC_WITH_CYCLE))
                                .statusCode())
                .isEqualTo(200);
        assertThat(reload(mine).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(paymentStatus(mine)).isEqualTo("CREATED");
        assertThat(refunds()).isEmpty();
    }

    @Test
    void paymentForgeryAnAmountOrCurrencyThatIsNotTheOrdersIsRefundedNeverConfirmed()
            throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();

        String[][] wrong = {
            {"pay_Less1", Long.toString(BASIC_WITH_CYCLE - 1), "INR"},
            {"pay_More1", Long.toString(BASIC_WITH_CYCLE + 1), "INR"},
            {"pay_Usd1", Long.toString(BASIC_WITH_CYCLE), "USD"}
        };
        for (String[] payment : wrong) {
            String body =
                    paymentEvent(
                            "payment.captured",
                            payment[0],
                            order,
                            Long.parseLong(payment[1]),
                            payment[2],
                            "captured");
            assertThat(deliver(body).statusCode()).isEqualTo(200);
            // Razorpay also sends order.paid for the same payment: the same refund, the same key.
            assertThat(deliver(body.replace("payment.captured", "order.paid")).statusCode())
                    .isEqualTo(200);
        }
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(auditTypes()).doesNotContain("BOOKING_CONFIRMED");
        assertRefundedOnce("pay_Less1", BASIC_WITH_CYCLE - 1);
        assertRefundedOnce("pay_More1", BASIC_WITH_CYCLE + 1);
        assertRefundedOnce("pay_Usd1", BASIC_WITH_CYCLE);
        assertThat(auditDetails("PAYMENT_REFUNDED"))
                .isNotEmpty()
                .allSatisfy(
                        detail ->
                                assertThat(detail.get("reason").asString())
                                        .isEqualTo("amount-mismatch"));
    }

    @Test
    void paymentForgeryACaptureForAnExpiredCancelledOrDraftBookingIsRefunded() throws Exception {
        // Cancelled after the order was made.
        JsonNode cancelled = pricedWithCycle(token);
        String cancelledOrder = startPayment(cancelled, token).get("orderId").asString();
        ok(cancel(fresh(cancelled)), 200);
        // Changed (back to DRAFT) after the order was made.
        JsonNode changed = pricedWithCycle(token);
        String changedOrder = startPayment(changed, token).get("orderId").asString();
        JsonNode draft = ok(patch(fresh(changed), Map.of("draftStep", 2)), 200);
        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        // A third that is left as a DRAFT until it expires (30 days untouched).
        JsonNode expiring = pricedWithCycle(token);
        String expiringOrder = startPayment(expiring, token).get("orderId").asString();
        ok(patch(fresh(expiring), Map.of("draftStep", 4)), 200);
        clock.advance(Duration.ofDays(31));
        assertThat(expiry.run().draftsExpired()).isEqualTo(2);
        assertThat(reload(expiring).getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(reload(changed).getStatus()).isEqualTo(BookingStatus.EXPIRED);

        for (String[] late :
                new String[][] {
                    {"pay_LateCancel1", cancelledOrder},
                    {"pay_LateDraft1", changedOrder},
                    {"pay_LateExpired1", expiringOrder}
                }) {
            String body = captured(late[0], late[1], BASIC_WITH_CYCLE);
            assertThat(deliver(body).statusCode()).isEqualTo(200);
            assertThat(deliver(body.replace("payment.captured", "order.paid")).statusCode())
                    .isEqualTo(200);
            assertRefundedOnce(late[0], BASIC_WITH_CYCLE);
        }
        assertThat(reload(cancelled).getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(reload(changed).getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(reload(expiring).getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(auditTypes()).doesNotContain("BOOKING_CONFIRMED");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
        assertThat(auditDetails("PAYMENT_REFUNDED"))
                .hasSize(3)
                .allSatisfy(
                        detail -> {
                            assertThat(detail.get("reason").asString())
                                    .isEqualTo("booking-not-payable");
                            assertThat(detail.get("stage").asString()).isEqualTo("requested");
                        });
    }

    @Test
    void paymentForgeryASecondCaptureIsRefundedAndTheFirstIsKept() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        assertThat(deliver(captured("pay_First1", order, BASIC_WITH_CYCLE)).statusCode())
                .isEqualTo(200);
        String second = captured("pay_Second1", order, BASIC_WITH_CYCLE);
        assertThat(deliver(second).statusCode()).isEqualTo(200);
        assertThat(deliver(second.replace("payment.captured", "order.paid")).statusCode())
                .isEqualTo(200);

        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertRefundedOnce("pay_Second1", BASIC_WITH_CYCLE);
        assertThat(refunds()).noneMatch(refund -> refund.path().contains("pay_First1"));
        assertThat(
                        jdbc.sql("select provider_payment_id from payments")
                                .query(String.class)
                                .single())
                .isEqualTo("pay_First1");
        // A paid booking cannot start another payment.
        assertProblem(startPaymentAnswer(priced, token), 409, "booking-not-payable");
        // One row per event that asked (payment.captured and order.paid), with the same key.
        assertThat(auditDetails("PAYMENT_REFUNDED"))
                .hasSize(2)
                .allSatisfy(
                        detail ->
                                assertThat(detail.get("reason").asString())
                                        .isEqualTo("duplicate-payment"));
    }

    @Test
    void paymentForgeryAForgedCheckoutAnswerConfirmsNothing() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        String right = checkoutSignature(order, "pay_Checkout1");

        List<HttpResponse<String>> refused =
                List.of(
                        verify(priced, order, "pay_Checkout1", "0".repeat(64), token),
                        verify(
                                priced,
                                order,
                                "pay_Checkout1",
                                right.toUpperCase(java.util.Locale.ROOT).replace('A', 'B'),
                                token),
                        verify(priced, order, "pay_Other1", right, token),
                        verify(
                                priced,
                                order,
                                "pay_Checkout1",
                                hmac(WEBHOOK_SECRET, order + "|pay_Checkout1"),
                                token),
                        verify(priced, order, "not-a-payment", right, token));
        for (HttpResponse<String> answer : refused) {
            assertProblem(answer, 400, "payment-not-verified");
        }
        HttpResponse<String> missing =
                call(
                        "POST",
                        "/api/v1/bookings/" + id(priced) + "/payments/verify",
                        Map.of("razorpay_order_id", order));
        assertThat(missing.statusCode()).isEqualTo(400);

        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(paymentStatus(priced)).isEqualTo("CREATED");
        assertThat(
                        jdbc.sql(
                                        "select count(*) from payments where provider_payment_id is not null")
                                .query(Integer.class)
                                .single())
                .isZero();
        assertThat(auditDetails("WEBHOOK_REJECTED"))
                .hasSize(refused.size())
                .allSatisfy(
                        detail ->
                                assertThat(detail.get("source").asString()).isEqualTo("checkout"));
    }

    @Test
    void confirmationOnlyByWebhookAValidCheckoutAnswerLeavesTheBookingWaiting() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();

        HttpResponse<String> checked =
                verify(priced, order, "pay_Valid1", checkoutSignature(order, "pay_Valid1"), token);
        assertThat(ok(checked, 200).get("status").asString()).isEqualTo("processing");
        // Sent again (a reload, a second tab): still only processing.
        assertThat(
                        ok(
                                        verify(
                                                priced,
                                                order,
                                                "pay_Valid1",
                                                checkoutSignature(order, "pay_Valid1"),
                                                token),
                                        200)
                                .get("status")
                                .asString())
                .isEqualTo("processing");
        JsonNode waiting = ok(call("GET", "/api/v1/bookings/" + id(priced), null), 200);
        assertThat(waiting.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
        assertThat(waiting.get("confirmedAt").isNull()).isTrue();
        assertThat(auditTypes()).doesNotContain("BOOKING_CONFIRMED", "PAYMENT_CAPTURED");

        assertThat(deliver(captured("pay_Valid1", order, BASIC_WITH_CYCLE)).statusCode())
                .isEqualTo(200);
        assertThat(
                        ok(call("GET", "/api/v1/bookings/" + id(priced), null), 200)
                                .get("status")
                                .asString())
                .isEqualTo("CONFIRMED");
        assertThat(
                        ok(
                                        verify(
                                                priced,
                                                order,
                                                "pay_Valid1",
                                                checkoutSignature(order, "pay_Valid1"),
                                                token),
                                        200)
                                .get("status")
                                .asString())
                .isEqualTo("confirmed");
    }

    // =========================================================================================
    // Race conditions
    // =========================================================================================

    @Test
    void raceTwoQuotesForTheLastPlaceOneWins() throws Exception {
        fill("PICKUP", FIRST_FREE, "morning", 9);
        String other = accessToken(otherStudent());
        JsonNode mine = draftWithPickup(FIRST_FREE, "morning");
        JsonNode theirs = draftWithPickup(FIRST_FREE, "morning", other);

        List<HttpResponse<String>> answers = new ArrayList<>();
        together(
                2,
                index -> {
                    HttpResponse<String> answer = index == 0 ? quote(mine) : quote(theirs, other);
                    synchronized (answers) {
                        answers.add(answer);
                    }
                    return answer.statusCode();
                });
        assertThat(answers)
                .extracting(HttpResponse::statusCode)
                .containsExactlyInAnyOrder(200, 409);
        assertThat(answers)
                .filteredOn(answer -> answer.statusCode() == 409)
                .singleElement()
                .satisfies(
                        answer ->
                                assertThat(json(answer).get("reason").asString())
                                        .isEqualTo("slot-full"));
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(10);
        assertThat(
                        Stream.of(reload(mine), reload(theirs))
                                .filter(
                                        booking ->
                                                booking.getStatus()
                                                        == BookingStatus.AWAITING_PAYMENT))
                .hasSize(1);
        // The loser keeps no price lines: the whole quote was rolled back.
        JsonNode loser = reload(mine).getStatus() == BookingStatus.AWAITING_PAYMENT ? theirs : mine;
        assertThat(priceLines(loser)).isZero();
        assertThat(reload(loser).getStatus()).isEqualTo(BookingStatus.DRAFT);
    }

    @Test
    void raceParallelStartPaymentClicksMakeOneOrder() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        List<String> orderIds = new ArrayList<>();
        List<Integer> statuses =
                together(
                        6,
                        index -> {
                            HttpResponse<String> answer = startPaymentAnswer(priced, token);
                            if (answer.statusCode() == 200) {
                                synchronized (orderIds) {
                                    orderIds.add(json(answer).get("orderId").asString());
                                }
                            }
                            return answer.statusCode();
                        });
        assertThat(statuses).containsOnly(200);
        assertThat(Set.copyOf(orderIds)).hasSize(1);
        assertThat(orders()).hasSize(1);
        assertThat(count("payments")).isEqualTo(1);
        assertThat(auditTypes().stream().filter("PAYMENT_ORDER_CREATED"::equals)).hasSize(1);
    }

    @Test
    void raceParallelDuplicateWebhooksConfirmOnce() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        String capturedBody = captured("pay_Dup1", order, BASIC_WITH_CYCLE);
        String paidBody = capturedBody.replace("payment.captured", "order.paid");
        String sameEvent = eventId();

        List<Integer> statuses =
                together(
                        12,
                        index ->
                                switch (index % 3) {
                                    case 0 ->
                                            webhook(
                                                            capturedBody,
                                                            sameEvent,
                                                            hmac(WEBHOOK_SECRET, capturedBody))
                                                    .statusCode();
                                    case 1 -> deliver(capturedBody).statusCode();
                                    default -> deliver(paidBody).statusCode();
                                });
        assertThat(statuses).containsOnly(200);
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(auditTypes().stream().filter("BOOKING_CONFIRMED"::equals)).hasSize(1);
        assertThat(auditTypes().stream().filter("PAYMENT_CAPTURED"::equals)).hasSize(1);
        assertThat(refunds()).isEmpty();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
        // One row per distinct event id: the 4 copies of the same one count once.
        assertThat(count("payment_webhook_events")).isEqualTo(9);
    }

    @Test
    void raceTheExpiryJobAndTheWebhookAtTheSameMomentConfirmOrRefundNeverBothOrNeither()
            throws Exception {
        List<String> outcomes = new ArrayList<>();
        for (int round = 0; round < 6; round++) {
            // A student of its own each round: a refunded capture keeps its booking open (known
            // limit: CAPTURED until refund.processed), so it could not be cancelled.
            String bearer = accessToken(otherStudent());
            JsonNode priced = pricedWithCycle(bearer, round % 2 == 0 ? "morning" : "midday");
            String order = startPayment(priced, bearer).get("orderId").asString();
            // Past the price (30 minutes) and the grace (15 minutes).
            clock.advance(Duration.ofMinutes(46));
            String body = captured("pay_Race" + round, order, BASIC_WITH_CYCLE);
            int refundsBefore = refunds().size();

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch go = new CountDownLatch(1);
                Future<Integer> webhook =
                        pool.submit(
                                () -> {
                                    go.await();
                                    return deliver(body).statusCode();
                                });
                Future<?> job =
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
            // The job skips a booking that the webhook holds: run it once more.
            expiry.run();

            BookingStatus status = reload(priced).getStatus();
            int refunded = refunds().size() - refundsBefore;
            String slot = round % 2 == 0 ? "morning" : "midday";
            if (status == BookingStatus.CONFIRMED) {
                assertThat(refunded).isZero();
            } else {
                assertThat(status).isEqualTo(BookingStatus.DRAFT);
                assertThat(refunded).isEqualTo(1);
            }
            assertHeldPlacesMatchTheCounters();
            outcomes.add(status + "@" + slot);
        }
        assertThat(outcomes).hasSize(6);
    }

    @Test
    void raceAChangeWhileAPaymentIsOnItsWayIsRefused() throws Exception {
        JsonNode priced = pricedWithCycle(token);
        String order = startPayment(priced, token).get("orderId").asString();
        assertThat(
                        deliver(
                                        paymentEvent(
                                                "payment.authorized",
                                                "pay_Auth1",
                                                order,
                                                BASIC_WITH_CYCLE,
                                                "INR",
                                                "authorized"))
                                .statusCode())
                .isEqualTo(200);

        JsonNode current = fresh(priced);
        assertProblem(patch(current, Map.of("draftStep", 2)), 409, "payment-in-progress");
        assertProblem(patch(current, Map.of("addOns", Map.of())), 409, "payment-in-progress");
        assertProblem(quote(current), 409, "payment-in-progress");
        assertProblem(cancel(current), 409, "payment-in-progress");
        assertProblem(startPaymentAnswer(current, token), 409, "payment-in-progress");
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reload(priced).getVersion()).isEqualTo(version(current));
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);

        // A change and the capture at the same moment: confirmed and unchanged, or changed and
        // refunded; never a confirmed booking that was changed.
        for (int round = 0; round < 5; round++) {
            // A student of its own each round: a refunded capture keeps its booking open.
            String bearer = accessToken(otherStudent());
            JsonNode booking = pricedWithCycle(bearer, "midday");
            String roundOrder = startPayment(booking, bearer).get("orderId").asString();
            String body = captured("pay_ChangeRace" + round, roundOrder, BASIC_WITH_CYCLE);
            int refundsBefore = refunds().size();
            List<Integer> statuses =
                    together(
                            2,
                            index ->
                                    index == 0
                                            ? deliver(body).statusCode()
                                            : patch(
                                                            booking,
                                                            Map.of("addOns", Map.of("cycle", 2)),
                                                            bearer)
                                                    .statusCode());
            Booking stored = reload(booking);
            int refunded = refunds().size() - refundsBefore;
            if (stored.getStatus() == BookingStatus.CONFIRMED) {
                assertThat(statuses.get(1)).isEqualTo(409);
                assertThat(refunded).isZero();
                assertThat(stored.getTotalPaise()).isEqualTo(BASIC_WITH_CYCLE);
            } else {
                assertThat(statuses.get(1)).isEqualTo(200);
                assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
                assertThat(refunded).isEqualTo(1);
            }
            assertHeldPlacesMatchTheCounters();
        }
    }

    // =========================================================================================
    // Slot capacity
    // =========================================================================================

    @Test
    void slotCapacityCannotBeExceededThroughAnyPath() throws Exception {
        long seed = 20_270_101L;
        Random random = new Random(seed);
        List<String> slots = List.of("morning", "midday");
        List<UserAccount> students = new ArrayList<>();
        Map<UUID, String> tokens = new HashMap<>();
        Map<UUID, UUID> addresses = new HashMap<>();
        Map<UUID, List<String>> bookingsOf = new HashMap<>();
        for (int i = 0; i < 8; i++) {
            UserAccount someone = i == 0 ? student : otherStudent();
            students.add(someone);
            tokens.put(someone.getId(), accessToken(someone));
            addresses.put(someone.getId(), saveAddress(tokens.get(someone.getId())));
            bookingsOf.put(someone.getId(), new ArrayList<>());
        }
        int clockMoves = 0;
        int payments = 0;
        int full = 0;
        for (int step = 0; step < 240; step++) {
            UserAccount someone = students.get(random.nextInt(students.size()));
            String bearer = tokens.get(someone.getId());
            List<String> own = bookingsOf.get(someone.getId());
            // Mostly one slot, so that its 10 places run out.
            String slot = slots.get(random.nextInt(5) == 0 ? 1 : 0);
            int action = random.nextInt(100);
            HttpResponse<String> answer;
            if (own.isEmpty() || action < 20) {
                answer =
                        call(
                                "POST",
                                "/api/v1/bookings",
                                Map.of("plan", "BASIC", "locationId", "lpu"),
                                bearer);
                if (answer.statusCode() == 201) {
                    own.add(id(json(answer)));
                }
            } else {
                String bookingId = own.get(random.nextInt(own.size()));
                JsonNode booking = json(call("GET", "/api/v1/bookings/" + bookingId, null, bearer));
                if (action < 35) {
                    answer =
                            patch(
                                    booking,
                                    Map.of(
                                            "pickup",
                                            visit(
                                                    FIRST_FREE,
                                                    slot,
                                                    addresses.get(someone.getId()))),
                                    bearer);
                } else if (action < 75) {
                    answer = quote(booking, bearer);
                } else if (action < 80) {
                    answer =
                            call(
                                    "POST",
                                    "/api/v1/bookings/" + bookingId + "/cancel",
                                    Map.of("version", version(booking)),
                                    bearer);
                } else if (action < 90 && payments < 10) {
                    answer = startPaymentAnswer(booking, bearer);
                    if (answer.statusCode() == 200) {
                        payments++;
                        String order = json(answer).get("orderId").asString();
                        assertThat(
                                        deliver(
                                                        captured(
                                                                "pay_Seq" + step,
                                                                order,
                                                                json(answer)
                                                                        .get("amountPaise")
                                                                        .asLong()))
                                                .statusCode())
                                .isEqualTo(200);
                    }
                } else if (action < 93 && clockMoves < 4) {
                    clockMoves++;
                    clock.advance(Duration.ofMinutes(46));
                    expiry.run();
                    for (UserAccount each : students) {
                        tokens.put(each.getId(), accessToken(each));
                    }
                    answer = null;
                } else {
                    // Several students price at the same moment.
                    List<Integer> burst =
                            together(
                                    students.size(),
                                    index -> {
                                        UserAccount racer = students.get(index);
                                        List<String> theirs = bookingsOf.get(racer.getId());
                                        if (theirs.isEmpty()) {
                                            return 0;
                                        }
                                        String racerToken = tokens.get(racer.getId());
                                        JsonNode racerBooking =
                                                json(
                                                        call(
                                                                "GET",
                                                                "/api/v1/bookings/"
                                                                        + theirs.getFirst(),
                                                                null,
                                                                racerToken));
                                        return quote(racerBooking, racerToken).statusCode();
                                    });
                    assertThat(burst).allSatisfy(status -> assertThat(status).isIn(0, 200, 409));
                    answer = null;
                }
            }
            if (answer != null) {
                assertThat(answer.statusCode())
                        .as("step " + step + ": " + answer.body())
                        .isLessThan(500);
                if (answer.statusCode() == 409 && answer.body().contains("\"slot-full\"")) {
                    full++;
                }
            }
            assertHeldPlacesMatchTheCounters();
        }
        // The sequence did reach the capacity, more than once.
        assertThat(full).as("quotes refused because the slot was full").isGreaterThan(1);
        // The expiry job at the end gives back what nobody paid for.
        clock.advance(Duration.ofMinutes(46));
        expiry.run();
        assertHeldPlacesMatchTheCounters();
        assertThat(
                        jdbc.sql("select coalesce(max(reserved), 0) from visit_slot_counters")
                                .query(Integer.class)
                                .single())
                .isLessThanOrEqualTo(10);
    }

    // =========================================================================================
    // Input hygiene
    // =========================================================================================

    @Test
    void inputHygieneHtmlAndScriptAreStoredAsTextAndAnsweredAsJsonOnly() throws Exception {
        String script = "<script>alert('x')</script><img src=x onerror=alert(1)>\"&amp;</textarea>";
        Map<String, Object> address = new LinkedHashMap<>(hostelAddress());
        address.put("hostel", "H<b>6</b>");
        address.put("room", "<svg onload=x>");
        address.put("landmark", script);
        address.put("label", "<i>Home</i>");
        HttpResponse<String> saved = call("POST", "/api/v1/addresses", address);
        JsonNode savedAddress = ok(saved, 201);
        assertThat(savedAddress.get("landmark").asString()).isEqualTo(script);
        assertThat(savedAddress.get("label").asString()).isEqualTo("<i>Home</i>");
        UUID addressId = UUID.fromString(savedAddress.get("id").asString());

        JsonNode draft = createDraft();
        HttpResponse<String> changed =
                patch(
                        draft,
                        Map.of(
                                "customerNote",
                                script + "\nsecond line",
                                "pickup",
                                visit(FIRST_FREE, "morning", addressId)));
        JsonNode view = ok(changed, 200);
        assertThat(view.get("customerNote").asString()).isEqualTo(script + "\nsecond line");
        assertThat(view.get("pickup").get("address").get("room").asString())
                .isEqualTo("<svg onload=x>");

        for (HttpResponse<String> answer :
                List.of(saved, changed, call("GET", "/api/v1/bookings/" + id(draft), null))) {
            assertThat(answer.headers().firstValue("Content-Type").orElseThrow())
                    .startsWith("application/json");
            assertThat(answer.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
            assertThat(answer.headers().firstValue("Content-Security-Policy").orElseThrow())
                    .contains("default-src 'none'");
            // A JSON string: quotes are escaped, so the text cannot end the string.
            assertThat(answer.body()).contains("\\\"&amp;</textarea>");
        }
        // Stored as typed: nothing is encoded or stripped on the way in.
        assertThat(
                        jdbc.sql("select customer_note from bookings where id = :id")
                                .param("id", UUID.fromString(id(draft)))
                                .query(String.class)
                                .single())
                .isEqualTo(script + "\nsecond line");
        assertThat(
                        jdbc.sql("select landmark from addresses where id = :id")
                                .param("id", addressId)
                                .query(String.class)
                                .single())
                .isEqualTo(script);
        // Asking for HTML gets no HTML.
        HttpResponse<String> html =
                send(
                        HttpRequest.newBuilder(uri("/api/v1/bookings/" + id(draft)))
                                .header("Authorization", "Bearer " + token)
                                .header("Accept", "text/html")
                                .GET());
        assertThat(html.headers().firstValue("Content-Type").orElse(""))
                .doesNotContain("text/html");
        assertThat(html.body()).doesNotContain("<script>");
    }

    @Test
    void inputHygieneControlCharactersAndOverLongValuesAreRefused() throws Exception {
        JsonNode draft = createDraft();
        List<String> badNotes =
                List.of(
                        "null\u0000byte",
                        "bell\u0007",
                        "escape\u001b[31m",
                        "delete\u007f",
                        "next line\u0085",
                        "tab\there",
                        "x".repeat(501));
        for (String note : badNotes) {
            assertProblem(patch(draft, Map.of("customerNote", note)), 400, "invalid");
        }
        // A lone surrogate can only be sent as a JSON escape.
        assertProblem(
                call(
                        "PATCH",
                        "/api/v1/bookings/" + id(draft),
                        "{\"version\": " + version(draft) + ", \"customerNote\": \"a\\ud800b\"}"),
                400,
                "invalid");
        assertThat(
                        ok(patch(draft, Map.of("customerNote", "x".repeat(500))), 200)
                                .get("customerNote")
                                .asString())
                .hasSize(500);

        List<Map.Entry<String, String>> badFields =
                List.of(
                        Map.entry("hostel", "Hostel\u0000 6"),
                        Map.entry("room", "R\n218"),
                        Map.entry("landmark", "x".repeat(121)),
                        Map.entry("label", "x".repeat(41)),
                        Map.entry("hostel", "x".repeat(81)));
        for (Map.Entry<String, String> field : badFields) {
            Map<String, Object> address = new LinkedHashMap<>(hostelAddress());
            address.put(field.getKey(), field.getValue());
            JsonNode problem =
                    assertProblem(call("POST", "/api/v1/addresses", address), 400, "invalid");
            // The field is named, the value never repeated.
            assertThat(problem.toString())
                    .contains(field.getKey())
                    .doesNotContain(field.getValue());
        }
        Map<String, Object> home = new LinkedHashMap<>();
        home.put("kind", "HOME");
        home.put("locationId", "lpu");
        home.put("house", "12");
        home.put("street", "Main road");
        home.put("city", "Phagwara");
        home.put("state", "Punjab");
        for (String pin : List.of("14441", "1444111", "044411", "14441a", "14441\u0000")) {
            home.put("pinCode", pin);
            assertProblem(call("POST", "/api/v1/addresses", home), 400, "invalid");
        }
        assertThat(count("addresses")).isZero();
    }

    @Test
    void inputHygieneInjectionPayloadsAreOnlyText() throws Exception {
        String injection = "x' or '1'='1'; drop table bookings; --";
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();
        JsonNode changed = ok(patch(draft, Map.of("customerNote", injection)), 200);
        assertThat(changed.get("customerNote").asString()).isEqualTo(injection);

        assertThat(
                        patch(
                                        changed,
                                        Map.of(
                                                "pickup",
                                                visit(FIRST_FREE, "morning' or '1'='1", address)))
                                .statusCode())
                .isEqualTo(400);
        assertThat(
                        call(
                                        "POST",
                                        "/api/v1/bookings",
                                        Map.of("plan", "BASIC' --", "locationId", "lpu"))
                                .statusCode())
                .isEqualTo(400);
        assertThat(
                        call(
                                        "POST",
                                        "/api/v1/bookings",
                                        Map.of("plan", "BASIC", "locationId", injection))
                                .statusCode())
                .isEqualTo(400);
        assertThat(
                        call(
                                        "GET",
                                        "/api/v1/bookings?before="
                                                + java.net.URLEncoder.encode(
                                                        injection, StandardCharsets.UTF_8),
                                        null)
                                .statusCode())
                .isEqualTo(400);
        assertThat(call("GET", "/api/v1/bookings?limit=1%20or%201=1", null).statusCode())
                .isEqualTo(400);
        assertThat(
                        call(
                                        "GET",
                                        "/api/v1/availability?kind=PICKUP&from="
                                                + java.net.URLEncoder.encode(
                                                        "2027-01-03' or '1'='1",
                                                        StandardCharsets.UTF_8)
                                                + "&to=2027-01-09",
                                        null)
                                .statusCode())
                .isEqualTo(400);

        assertThat(count("bookings")).isEqualTo(1);
        assertThat(count("visits")).isZero();
    }

    /**
     * Every SQL statement in the code is a constant: string literals and constants only, joined
     * with {@code +}. Values always go in as parameters ({@code :name} or {@code ?1}), never as
     * part of the text, so no request can change a statement. Covers all of src/main/java.
     */
    @Test
    void parameterisedQueriesOnlyNoStatementIsBuiltFromValues() throws Exception {
        Path sources = Path.of("src/main/java");
        assertThat(sources).isDirectory();
        Pattern statement =
                Pattern.compile(
                        "(@Query|@NativeQuery|\\.sql|createNativeQuery|createQuery|createStatement"
                                + "|prepareStatement|\\.execute|\\.update|\\.query|\\.batchUpdate)\\s*\\(");
        Pattern sqlWords =
                Pattern.compile(
                        "(?i)\\b(select|insert|update|delete)\\b.*\\b(from|into|set|where)\\b");
        List<String> problems = new ArrayList<>();
        int checked = 0;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(sources)) {
            files = walk.filter(file -> file.toString().endsWith(".java")).toList();
        }
        for (Path file : files) {
            String code = Files.readString(file);
            Matcher call = statement.matcher(code);
            while (call.find()) {
                String argument = firstArgument(code, call.end());
                boolean alwaysSql = !call.group(1).matches("\\.(execute|update|query|batchUpdate)");
                if (argument == null
                        || argument.isBlank()
                        || (!alwaysSql && !containsSqlLiteral(argument, sqlWords))) {
                    continue;
                }
                checked++;
                // Strip the string literals and text blocks; what is left may only be +, commas,
                // whitespace and UPPER_CASE constants (or attribute names of @Query).
                String rest =
                        argument.replaceAll("(?s)\"\"\".*?\"\"\"", "")
                                .replaceAll("\"(\\\\.|[^\"\\\\])*\"", "");
                for (String token : rest.split("[\\s+,()=]+")) {
                    if (token.isEmpty() || token.matches("value|nativeQuery|true|false")) {
                        continue;
                    }
                    if (token.matches("[A-Z][A-Z0-9_]*")
                            && Pattern.compile("\\bString " + token + "\\s*=\\s*\"")
                                    .matcher(code)
                                    .find()) {
                        continue;
                    }
                    problems.add(sources.relativize(file) + ": " + token);
                }
            }
        }
        assertThat(checked).as("statements found").isGreaterThan(20);
        assertThat(problems).as("statements built from something other than constants").isEmpty();
    }

    // =========================================================================================
    // Secrets and personal data
    // =========================================================================================

    @Test
    void secretsHygieneAWholeBookingAndPaymentLeaveNoSecretOrPersonalDataBehind(
            CapturedOutput output) throws Exception {
        String email = "asha.secret@example.in";
        UserAccount asha = users.findById(student.getId()).orElseThrow();
        asha.changeEmail(email, clock.instant());
        users.save(asha);
        String phone = asha.getPhone();
        List<String> answers = new ArrayList<>();

        UUID address = saveAddress(token);
        JsonNode draft = createDraft();
        answers.add(patch(draft, Map.of("customerNote", NOTE)).body());
        draft = fresh(draft);
        answers.add(
                patch(
                                draft,
                                Map.of(
                                        "pickup",
                                        visit(FIRST_FREE, "morning", address),
                                        "customerNote",
                                        "x\u0000"))
                        .body());
        draft =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "addOns",
                                        Map.of("cycle", 1),
                                        "pickup",
                                        visit(FIRST_FREE, "morning", address))),
                        200);
        answers.add(patch(draft, Map.of("addOns", Map.of("gold", 1))).body());
        JsonNode priced = ok(quote(draft), 200);
        HttpResponse<String> started = startPaymentAnswer(priced, token);
        answers.add(started.body());
        String order = json(started).get("orderId").asString();
        String paymentId = "pay_Secret1";
        String signature = checkoutSignature(order, paymentId);

        answers.add(verify(priced, order, paymentId, "0".repeat(64), token).body());
        answers.add(verify(priced, order, paymentId, signature, token).body());
        String body = captured(paymentId, order, BASIC_WITH_CYCLE);
        String webhookSignature = hmac(WEBHOOK_SECRET, body);
        answers.add(webhook(body, eventId(), "f".repeat(64)).body());
        answers.add(webhook(body, eventId(), webhookSignature).body());
        // A second payment, refunded.
        String second = captured("pay_Secret2", order, BASIC_WITH_CYCLE);
        answers.add(deliver(second).body());
        answers.add(call("GET", "/api/v1/bookings/" + id(priced), null).body());
        answers.add(call("GET", "/api/v1/bookings", null).body());
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.CONFIRMED);

        List<String> secrets =
                List.of(
                        KEY_SECRET,
                        WEBHOOK_SECRET,
                        signature,
                        webhookSignature,
                        PAYER_EMAIL,
                        PAYER_CONTACT,
                        PAYER_VPA,
                        "acc_AttackAccount",
                        "SecretCardNetwork",
                        phone,
                        phone.substring(3),
                        email);
        List<String> personal = List.of(HOSTEL, ROOM, NOTE, "Near the mess");

        // Answers: no secret, and nothing of Razorpay's beyond what the checkout needs.
        String allAnswers = String.join("\n", answers);
        assertThat(allAnswers).doesNotContain(secrets);
        assertThat(allAnswers).doesNotContain(paymentId, "pay_Secret2");
        // Logs: no secret and no personal data; Razorpay's ids of payments are not logged either.
        assertThat(output.getAll()).doesNotContain(secrets).doesNotContain(personal);
        assertThat(output.getAll()).doesNotContain(paymentId, "pay_Secret2", body);
        // The audit log and the payment tables: ids, statuses, amounts and reasons only.
        String stored = storedRows("audit_events", "payments", "payment_webhook_events");
        assertThat(stored).doesNotContain(secrets).doesNotContain(personal);
        assertThat(storedRows("audit_events")).doesNotContain(paymentId, "pay_Secret2", order);
        // Redis: keys and values.
        StringBuilder redisContent = new StringBuilder();
        for (String key : redis.keys("*")) {
            redisContent.append(key).append('\n');
            DataType type = redis.type(key);
            if (type == DataType.STRING) {
                redisContent.append(redis.opsForValue().get(key));
            } else if (type == DataType.ZSET) {
                redisContent.append(redis.opsForZSet().range(key, 0, -1));
            } else if (type == DataType.HASH) {
                redisContent.append(redis.opsForHash().entries(key));
            }
            redisContent.append('\n');
        }
        assertThat(redisContent.toString())
                .doesNotContain(secrets)
                .doesNotContain(personal)
                .doesNotContain(order, paymentId);
    }

    // =========================================================================================
    // Rate limits
    // =========================================================================================

    @Test
    void rateLimitsEveryBookingAndPaymentAddressAnswers429WithRetryAfter() throws Exception {
        // Booking writes: 60 a minute per user, refused ones included.
        JsonNode draft = createDraft();
        for (int i = 1; i < 60; i++) {
            assertThat(
                            call("PATCH", "/api/v1/bookings/" + id(draft), Map.of("version", -1))
                                    .statusCode())
                    .isNotEqualTo(429);
        }
        assertLimited(patch(fresh(draft), Map.of("draftStep", 2)));
        assertLimited(call("POST", "/api/v1/addresses", hostelAddress()));

        // Reads: 120 a minute per user.
        String reader = accessToken(otherStudent());
        for (int i = 0; i < 120; i++) {
            assertThat(call("GET", "/api/v1/bookings", null, reader).statusCode()).isEqualTo(200);
        }
        assertLimited(call("GET", "/api/v1/addresses", null, reader));

        // The calendar: 120 a minute per user.
        String watcher = accessToken(otherStudent());
        String availability = "/api/v1/availability?kind=PICKUP&from=2027-01-03&to=2027-01-09";
        for (int i = 0; i < 120; i++) {
            assertThat(call("GET", availability, null, watcher).statusCode()).isEqualTo(200);
        }
        assertLimited(call("GET", availability, null, watcher));

        // Starting a payment: 20 per user in 15 minutes.
        String payer = accessToken(otherStudent());
        JsonNode priced = pricedWithCycle(payer);
        for (int i = 0; i < 20; i++) {
            assertThat(startPaymentAnswer(priced, payer).statusCode()).isEqualTo(200);
        }
        assertLimited(startPaymentAnswer(priced, payer));
        // Checking the checkout's answer: 30 per user in 15 minutes.
        for (int i = 0; i < 30; i++) {
            assertThat(
                            verify(
                                            priced,
                                            "order_Guess" + i,
                                            "pay_Guess" + i,
                                            "0".repeat(64),
                                            payer)
                                    .statusCode())
                    .isEqualTo(400);
        }
        assertLimited(verify(priced, "order_Guess", "pay_Guess", "0".repeat(64), payer));

        // The webhook: 600 per client address in a minute, before the signature is checked.
        String subject = ClientIp.rateLimitSubject(InetAddress.getByName("127.0.0.1"));
        for (int i = 0; i < 600; i++) {
            rateLimiter.check("razorpay-webhook-ip", subject, 600, Duration.ofMinutes(1));
        }
        String body = captured("pay_Limited1", "order_Limited1", BASIC_WITH_CYCLE);
        assertLimited(webhook(body, eventId(), hmac(WEBHOOK_SECRET, body)));
        assertThat(count("payment_webhook_events")).isZero();
    }

    // =========================================================================================
    // Helpers
    // =========================================================================================

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Status, content type, Retry-After and the body with the request ID taken out. */
    private String normalised(HttpResponse<String> answer) {
        return answer.statusCode()
                + " "
                + answer.headers().firstValue("Content-Type").orElse("")
                + " "
                + answer.headers().firstValue("Retry-After").orElse("-")
                + " "
                + REQUEST_ID.matcher(answer.body()).replaceAll("<request-id>");
    }

    private void assertLimited(HttpResponse<String> answer) {
        JsonNode problem = assertProblem(answer, 429, "too-many-attempts");
        long wait = Long.parseLong(answer.headers().firstValue("Retry-After").orElseThrow());
        assertThat(wait).isPositive();
        assertThat(problem.get("retryAfter").asLong()).isEqualTo(wait);
    }

    /** The booking as the API has it now. */
    private JsonNode fresh(JsonNode booking) throws Exception {
        return fresh(booking, token);
    }

    private JsonNode fresh(JsonNode booking, String bearer) throws Exception {
        return ok(call("GET", "/api/v1/bookings/" + id(booking), null, bearer), 200);
    }

    private JsonNode cancel(JsonNode booking, String bearer) throws Exception {
        return json(
                call(
                        "POST",
                        "/api/v1/bookings/" + id(booking) + "/cancel",
                        Map.of("version", version(booking)),
                        bearer));
    }

    private JsonNode pricedWithCycle(String bearer) throws Exception {
        return pricedWithCycle(bearer, "morning");
    }

    /** A booking of the Basic plan with a cycle, priced through the API and waiting for payment. */
    private JsonNode pricedWithCycle(String bearer, String slot) throws Exception {
        UUID address = saveAddress(bearer);
        JsonNode draft = createDraft(bearer);
        JsonNode filled =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "addOns",
                                        Map.of("cycle", 1),
                                        "pickup",
                                        visit(FIRST_FREE, slot, address)),
                                bearer),
                        200);
        JsonNode priced = ok(quote(filled, bearer), 200);
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(BASIC_WITH_CYCLE);
        return priced;
    }

    private HttpResponse<String> startPaymentAnswer(JsonNode booking, String bearer)
            throws Exception {
        return call("POST", "/api/v1/bookings/" + id(booking) + "/payments", null, bearer);
    }

    private JsonNode startPayment(JsonNode booking, String bearer) throws Exception {
        JsonNode started = ok(startPaymentAnswer(booking, bearer), 200);
        assertThat(started.get("amountPaise").asLong())
                .isEqualTo(booking.get("totalPaise").asLong());
        assertThat(started.get("keyId").asString()).isEqualTo(KEY_ID);
        return started;
    }

    private static Map<String, Object> checkout(String order, String payment, String signature) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("razorpay_order_id", order);
        answer.put("razorpay_payment_id", payment);
        answer.put("razorpay_signature", signature);
        return answer;
    }

    private HttpResponse<String> verify(
            JsonNode booking, String order, String payment, String signature, String bearer)
            throws Exception {
        return call(
                "POST",
                "/api/v1/bookings/" + id(booking) + "/payments/verify",
                checkout(order, payment, signature),
                bearer);
    }

    private static String checkoutSignature(String order, String payment) {
        return hmac(KEY_SECRET, order + "|" + payment);
    }

    private static String hmac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String eventId() {
        return "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
    }

    /** A Razorpay event about a payment, with the payer's data that must never be kept. */
    private String paymentEvent(
            String type,
            String paymentId,
            String orderId,
            long amount,
            String currency,
            String status) {
        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("id", paymentId);
        entity.put("entity", "payment");
        entity.put("amount", amount);
        entity.put("currency", currency);
        entity.put("status", status);
        entity.put("order_id", orderId);
        entity.put("method", "upi");
        entity.put("captured", status.equals("captured"));
        entity.put("email", PAYER_EMAIL);
        entity.put("contact", PAYER_CONTACT);
        entity.put("vpa", PAYER_VPA);
        entity.put("card", Map.of("last4", "4111", "network", "SecretCardNetwork"));
        if (status.equals("failed")) {
            entity.put("error_code", "BAD_REQUEST_ERROR");
            entity.put("error_reason", "payment_failed");
            entity.put("error_description", "Call " + PAYER_CONTACT);
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("entity", "event");
        event.put("account_id", "acc_AttackAccount");
        event.put("event", type);
        event.put("contains", List.of("payment"));
        event.put("payload", Map.of("payment", Map.of("entity", entity)));
        event.put("created_at", 1_798_797_600L);
        return jsonMapper.writeValueAsString(event);
    }

    private String captured(String paymentId, String orderId, long amount) {
        return paymentEvent("payment.captured", paymentId, orderId, amount, "INR", "captured");
    }

    private HttpResponse<String> webhook(String body, String eventId, String signature)
            throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(uri(WEBHOOK))
                        .header("Content-Type", "application/json")
                        .header("X-Razorpay-Event-Id", eventId)
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (signature != null) {
            request.header("X-Razorpay-Signature", signature);
        }
        return send(request);
    }

    /** A genuine event: signed with the webhook secret, with a new event id. */
    private HttpResponse<String> deliver(String body) throws Exception {
        return webhook(body, eventId(), hmac(WEBHOOK_SECRET, body));
    }

    private List<FakeRazorpay.Received> orders() {
        return RAZORPAY.received("POST", "/v1/orders");
    }

    private List<FakeRazorpay.Received> refunds() {
        return RAZORPAY.received("POST", "/v1/payments/").stream()
                .filter(request -> request.path().endsWith("/refund"))
                .toList();
    }

    /**
     * Razorpay was asked to refund this payment in full, and every request for it carried the same
     * idempotency key, so it is refunded once however often the event came.
     */
    private void assertRefundedOnce(String paymentId, long amount) {
        List<FakeRazorpay.Received> asked =
                refunds().stream()
                        .filter(
                                request ->
                                        request.path()
                                                .equals("/v1/payments/" + paymentId + "/refund"))
                        .toList();
        assertThat(asked).as(paymentId).isNotEmpty();
        assertThat(asked.stream().map(request -> request.header("X-Refund-Idempotency")).distinct())
                .as(paymentId)
                .singleElement()
                .isNotNull();
        for (FakeRazorpay.Received request : asked) {
            assertThat(jsonMapper.readTree(request.body()).get("amount").asLong())
                    .isEqualTo(amount);
        }
    }

    private String paymentStatus(JsonNode booking) {
        return jdbc.sql(
                        "select status from payments where booking_id = :id order by created_at desc limit 1")
                .param("id", UUID.fromString(id(booking)))
                .query(String.class)
                .single();
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Integer.class).single();
    }

    private String storedRows(String... tables) {
        List<String> rows = new ArrayList<>();
        for (String table : tables) {
            rows.addAll(
                    jdbc.sql("select row_to_json(t)::text from " + table + " t")
                            .query(String.class)
                            .list());
        }
        return String.join("\n", rows);
    }

    /**
     * Every counter equals the number of bookings that hold a place there (waiting for payment or
     * confirmed), and none is above the capacity of 10.
     */
    private void assertHeldPlacesMatchTheCounters() {
        Map<String, Integer> held = new HashMap<>();
        jdbc.sql(
                        "select v.kind, v.visit_date, v.slot_id, count(*) as held from visits v"
                                + " join bookings b on b.id = v.booking_id"
                                + " where b.status in ('AWAITING_PAYMENT', 'CONFIRMED')"
                                + " group by v.kind, v.visit_date, v.slot_id")
                .query()
                .listOfRows()
                .forEach(
                        row ->
                                held.put(
                                        row.get("kind")
                                                + " "
                                                + row.get("visit_date")
                                                + " "
                                                + row.get("slot_id"),
                                        ((Number) row.get("held")).intValue()));
        Map<String, Integer> counters = new HashMap<>();
        jdbc.sql(
                        "select kind, visit_date, slot_id, reserved from visit_slot_counters where reserved > 0")
                .query()
                .listOfRows()
                .forEach(
                        row ->
                                counters.put(
                                        row.get("kind")
                                                + " "
                                                + row.get("visit_date")
                                                + " "
                                                + row.get("slot_id"),
                                        ((Number) row.get("reserved")).intValue()));
        assertThat(counters).isEqualTo(held);
        assertThat(counters.values()).allSatisfy(reserved -> assertThat(reserved).isBetween(1, 10));
    }

    /** The text of the first argument of a call whose {@code (} ends at {@code start}. */
    private static String firstArgument(String code, int start) {
        int depth = 1;
        boolean inString = false;
        for (int i = start; i < code.length(); i++) {
            char c = code.charAt(i);
            if (code.startsWith("\"\"\"", i)) {
                int end = code.indexOf("\"\"\"", i + 3);
                if (end < 0) {
                    return null;
                }
                i = end + 2;
                continue;
            }
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return code.substring(start, i);
                }
            } else if (c == ',' && depth == 1) {
                return code.substring(start, i);
            }
        }
        return null;
    }

    private static boolean containsSqlLiteral(String argument, Pattern sqlWords) {
        Matcher literal =
                Pattern.compile("(?s)\"\"\"(.*?)\"\"\"|\"((\\\\.|[^\"\\\\])*)\"").matcher(argument);
        StringBuilder text = new StringBuilder();
        while (literal.find()) {
            text.append(literal.group(1) != null ? literal.group(1) : literal.group(2)).append(' ');
        }
        return sqlWords.matcher(text).find();
    }
}
