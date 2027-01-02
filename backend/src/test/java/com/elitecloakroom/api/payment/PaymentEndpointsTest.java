package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.StatusActor;
import com.elitecloakroom.api.user.UserAccount;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** Starting a payment and checking the checkout's answer, over real HTTP. */
class PaymentEndpointsTest extends PaymentTestSupport {

    private HttpRequest.Builder start(Booking booking, String token) {
        return start(booking.getId(), token);
    }

    private HttpRequest.Builder start(UUID bookingId, String token) {
        HttpRequest.Builder request = post("/api/v1/bookings/" + bookingId + "/payments", "");
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private HttpRequest.Builder verify(
            Booking booking, String token, String orderId, String paymentId, String signature) {
        String body =
                jsonMapper.writeValueAsString(
                        Map.of(
                                "razorpay_order_id", orderId,
                                "razorpay_payment_id", paymentId,
                                "razorpay_signature", signature));
        return post("/api/v1/bookings/" + booking.getId() + "/payments/verify", body)
                .header("Authorization", "Bearer " + token);
    }

    private static String checkoutSignature(String orderId, String paymentId) {
        return RazorpaySignatures.hmacHex(
                KEY_SECRET.getBytes(StandardCharsets.UTF_8),
                (orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void startsAnOrderForTheServerTotalAndReusesItOnADoubleClick(CapturedOutput output)
            throws Exception {
        Booking booking = awaitingPayment(student);
        String token = accessToken(student);

        HttpResponse<String> first = send(start(booking, token));

        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        JsonNode body = json(first);
        assertThat(body.get("keyId").asString()).isEqualTo(KEY_ID);
        assertThat(body.get("orderId").asString()).startsWith("order_Fake");
        assertThat(body.get("amountPaise").asLong()).isEqualTo(85_800);
        assertThat(body.get("currency").asString()).isEqualTo("INR");
        assertThat(body.get("bookingReference").asString()).isEqualTo(booking.getReference());
        assertThat(body.get("prefill").get("name").asString()).isEqualTo("Student");
        assertThat(first.body()).doesNotContain(KEY_SECRET, WEBHOOK_SECRET, student.getPhone());

        List<FakeRazorpay.Received> orders = RAZORPAY.received("POST", "/v1/orders");
        assertThat(orders).hasSize(1);
        JsonNode order = jsonMapper.readTree(orders.getFirst().body());
        assertThat(order.get("amount").asLong()).isEqualTo(85_800);
        assertThat(order.get("currency").asString()).isEqualTo("INR");
        assertThat(order.get("receipt").asString()).isEqualTo(booking.getReference());
        assertThat(order.get("partial_payment").asBoolean()).isFalse();
        assertThat(order.get("notes").get("booking_id").asString())
                .isEqualTo(booking.getId().toString());
        assertThat(orders.getFirst().header("Authorization"))
                .isEqualTo(
                        "Basic "
                                + Base64.getEncoder()
                                        .encodeToString(
                                                (KEY_ID + ":" + KEY_SECRET)
                                                        .getBytes(StandardCharsets.UTF_8)));

        // A double click: the same order, no second order at Razorpay.
        HttpResponse<String> second = send(start(booking, token));
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(json(second).get("orderId").asString())
                .isEqualTo(body.get("orderId").asString());
        assertThat(RAZORPAY.received("POST", "/v1/orders")).hasSize(1);

        List<Payment> stored = payments.findForSystemByBookingId(booking.getId());
        assertThat(stored)
                .singleElement()
                .satisfies(
                        payment -> {
                            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CREATED);
                            assertThat(payment.getAmountPaise()).isEqualTo(85_800);
                            assertThat(payment.getProviderOrderId())
                                    .isEqualTo(body.get("orderId").asString());
                        });
        assertThat(audit("PAYMENT_ORDER_CREATED"))
                .singleElement()
                .satisfies(
                        row ->
                                assertThat(detail(row).get("amountPaise").asLong())
                                        .isEqualTo(85_800));
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(output.getAll()).doesNotContain(KEY_SECRET, WEBHOOK_SECRET);
    }

    @Test
    void aNewPriceGetsANewOrderOfTheNewAmount() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment old = order(booking, 50_000);

        HttpResponse<String> response = send(start(booking, accessToken(student)));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json(response).get("orderId").asString()).isNotEqualTo(old.getProviderOrderId());
        assertThat(json(response).get("amountPaise").asLong()).isEqualTo(85_800);
        assertThat(payments.findForSystemByBookingId(booking.getId())).hasSize(2);
    }

    @Test
    void anotherStudentsBookingLooksLikeNoBooking() throws Exception {
        Booking booking = awaitingPayment(student);
        UserAccount other = BookingRows.user(users, clock.instant());
        String token = accessToken(other);

        HttpResponse<String> theirs = send(start(booking, token));
        HttpResponse<String> missing = send(start(UUID.randomUUID(), token));

        assertProblem(theirs, 404, null);
        assertProblem(missing, 404, null);
        assertThat(json(theirs).get("detail")).isEqualTo(json(missing).get("detail"));
        assertThat(RAZORPAY.received()).isEmpty();
        assertThat(payments.findForSystemByBookingId(booking.getId())).isEmpty();

        // Nor can another student check a checkout for it.
        Payment payment = order(booking, 85_800);
        HttpResponse<String> verify =
                send(
                        verify(
                                booking,
                                token,
                                payment.getProviderOrderId(),
                                "pay_T1",
                                checkoutSignature(payment.getProviderOrderId(), "pay_T1")));
        assertProblem(verify, 404, null);
        assertThat(reload(payment).getProviderPaymentId()).isNull();
    }

    @Test
    void needsALogin() throws Exception {
        Booking booking = awaitingPayment(student);

        assertThat(send(start(booking, null)).statusCode()).isEqualTo(401);
        assertThat(send(start(booking, "not-a-token")).statusCode()).isEqualTo(401);
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void answersUnavailableWhileOnlinePaymentIsOff() throws Exception {
        Booking booking = awaitingPayment(student);
        Mockito.when(onOff.isOn()).thenReturn(false);
        String token = accessToken(student);

        assertProblem(send(start(booking, token)), 503, "payments-unavailable");
        assertProblem(
                send(verify(booking, token, "order_X1", "pay_X1", "0".repeat(64))),
                503,
                "payments-unavailable");
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void refusesABookingThatDoesNotWaitForPayment() throws Exception {
        Booking draft = bookings.save(BookingRows.draft(student, clock.instant()));
        Booking expired = BookingRows.awaitingPayment(student, clock.instant());
        expired.moveTo(BookingStatus.EXPIRED, StatusActor.SYSTEM, clock.instant());
        expired = bookings.save(expired);
        String token = accessToken(student);

        assertProblem(send(start(draft, token)), 409, "booking-not-payable");
        assertProblem(send(start(expired, token)), 409, "booking-not-payable");
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void refusesAnExpiredPrice() throws Exception {
        Booking booking = awaitingPayment(student);
        clock.advance(Duration.ofMinutes(15));

        assertProblem(send(start(booking, accessToken(student))), 409, "quote-expired");
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void refusesANewOrderWhileAPaymentIsBeingTaken() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        payment.markAuthorized("pay_T2", PaymentMethod.UPI, clock.instant());
        payments.save(payment);

        assertProblem(send(start(booking, accessToken(student))), 409, "payment-in-progress");
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void aRazorpayFailureStoresNothingAndLeaksNothing(CapturedOutput output) throws Exception {
        Booking booking = awaitingPayment(student);
        RAZORPAY.failWith(500);

        HttpResponse<String> response = send(start(booking, accessToken(student)));

        assertProblem(response, 503, "payment-provider-unavailable");
        assertThat(response.body()).doesNotContain("leaky-detail");
        assertThat(payments.findForSystemByBookingId(booking.getId())).isEmpty();
        assertThat(auditTypes()).doesNotContain("PAYMENT_ORDER_CREATED");
        assertThat(output.getAll()).doesNotContain("leaky-detail", "+919812345678", KEY_SECRET);
        // A POST is never repeated by itself.
        assertThat(RAZORPAY.received("POST", "/v1/orders")).hasSize(1);
    }

    @Test
    void startingIsLimitedPerUser() throws Exception {
        Booking booking = awaitingPayment(student);
        String token = accessToken(student);
        for (int i = 0; i < 5; i++) {
            assertThat(send(start(booking, token)).statusCode()).isEqualTo(200);
        }

        HttpResponse<String> limited = send(start(booking, token));

        assertProblem(limited, 429, "too-many-attempts");
        assertThat(limited.headers().firstValue("Retry-After")).isPresent();
    }

    @Test
    void aValidCheckoutAnswerRecordsThePaymentButNeverConfirms(CapturedOutput output)
            throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String orderId = payment.getProviderOrderId();
        String signature = checkoutSignature(orderId, "pay_T3");

        HttpResponse<String> response =
                send(verify(booking, accessToken(student), orderId, "pay_T3", signature));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(json(response).get("status").asString()).isEqualTo("processing");
        Payment stored = reload(payment);
        assertThat(stored.getProviderPaymentId()).isEqualTo("pay_T3");
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.CREATED);
        Booking unchanged = reload(booking);
        assertThat(unchanged.getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(unchanged.getConfirmedAt()).isNull();
        assertThat(auditTypes()).doesNotContain("BOOKING_CONFIRMED", "PAYMENT_CAPTURED");
        assertThat(output.getAll()).doesNotContain(signature, KEY_SECRET);
        assertThat(everythingStored()).doesNotContain(signature);
    }

    @Test
    void saysConfirmedOnceTheWebhookHasConfirmed() throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        payment.markCaptured("pay_T4", PaymentMethod.CARD, clock.instant());
        payments.save(payment);
        booking.moveTo(BookingStatus.CONFIRMED, StatusActor.SYSTEM, clock.instant());
        bookings.save(booking);
        String orderId = payment.getProviderOrderId();

        HttpResponse<String> response =
                send(
                        verify(
                                booking,
                                accessToken(student),
                                orderId,
                                "pay_T4",
                                checkoutSignature(orderId, "pay_T4")));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json(response).get("status").asString()).isEqualTo("confirmed");
    }

    @Test
    void aWrongCheckoutSignatureIsRefusedAndAudited(CapturedOutput output) throws Exception {
        Booking booking = awaitingPayment(student);
        Payment payment = order(booking, 85_800);
        String orderId = payment.getProviderOrderId();
        String good = checkoutSignature(orderId, "pay_T5");
        String token = accessToken(student);
        Booking otherBooking = awaitingPayment(student);
        Payment otherOrder = order(otherBooking, 85_800);

        List<HttpResponse<String>> refused =
                List.of(
                        // Signed for another payment id.
                        send(verify(booking, token, orderId, "pay_T6", good)),
                        // Signed with another secret.
                        send(
                                verify(
                                        booking,
                                        token,
                                        orderId,
                                        "pay_T5",
                                        RazorpaySignatures.hmacHex(
                                                "another-secret-0000"
                                                        .getBytes(StandardCharsets.UTF_8),
                                                (orderId + "|pay_T5")
                                                        .getBytes(StandardCharsets.UTF_8)))),
                        send(verify(booking, token, orderId, "pay_T5", "not-hex")),
                        // A correctly signed answer for an order of another booking.
                        send(
                                verify(
                                        booking,
                                        token,
                                        otherOrder.getProviderOrderId(),
                                        "pay_T5",
                                        checkoutSignature(
                                                otherOrder.getProviderOrderId(), "pay_T5"))));

        for (HttpResponse<String> response : refused) {
            JsonNode problem = assertProblem(response, 400, "payment-not-verified");
            assertThat(problem.get("detail").asString())
                    .isEqualTo("The payment could not be verified.");
        }
        assertThat(reload(payment).getProviderPaymentId()).isNull();
        assertThat(reload(otherOrder).getProviderPaymentId()).isNull();
        assertThat(reload(booking).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        List<Map<String, Object>> rejected = audit("WEBHOOK_REJECTED");
        assertThat(rejected).hasSize(4);
        assertThat(rejected)
                .allSatisfy(
                        row -> {
                            assertThat(row.get("user_id")).isEqualTo(student.getId());
                            assertThat(detail(row).get("source").asString()).isEqualTo("checkout");
                        });
        assertThat(everythingStored()).doesNotContain(good);
        assertThat(output.getAll()).doesNotContain(good, KEY_SECRET);
    }
}
