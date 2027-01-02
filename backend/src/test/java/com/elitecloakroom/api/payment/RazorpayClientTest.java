package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The calls to Razorpay, against {@link FakeRazorpay}. */
class RazorpayClientTest {

    private static final FakeRazorpay RAZORPAY = new FakeRazorpay();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String KEY_SECRET = "CLIENTKEYSECRET" + "p".repeat(10);

    private RazorpayClient client;

    @BeforeEach
    void setUp() {
        RAZORPAY.reset();
        client = client(Duration.ofSeconds(2));
    }

    @AfterAll
    static void stop() {
        RAZORPAY.close();
    }

    private static RazorpayClient client(Duration readTimeout) {
        PaymentProperties properties =
                new PaymentProperties(
                        false,
                        new PaymentProperties.Razorpay(
                                "rzp_test_" + "K".repeat(14),
                                KEY_SECRET,
                                null,
                                URI.create(RAZORPAY.baseUrl()),
                                Duration.ofSeconds(1),
                                readTimeout),
                        20,
                        30,
                        Duration.ofMinutes(15),
                        600);
        return new RazorpayClient(
                RazorpayCredentials.check(properties, false),
                Duration.ofSeconds(1),
                readTimeout,
                JSON);
    }

    @Test
    void makesAnOrderOfExactlyTheAmount() {
        UUID bookingId = UUID.randomUUID();

        String orderId = client.createOrder(85_800, "ECR-7K3M9QXD", bookingId);

        assertThat(orderId).startsWith("order_Fake");
        JsonNode sent = JSON.readTree(RAZORPAY.received("POST", "/v1/orders").getFirst().body());
        assertThat(sent.get("amount").asLong()).isEqualTo(85_800);
        assertThat(sent.get("currency").asString()).isEqualTo("INR");
        assertThat(sent.get("receipt").asString()).isEqualTo("ECR-7K3M9QXD");
        assertThat(sent.get("notes").get("booking_id").asString()).isEqualTo(bookingId.toString());
    }

    @Test
    void refusesAnOrderAnswerThatIsNotTheOrderAskedFor() {
        RAZORPAY.answerOrdersWith("{\"id\":\"order_X1\",\"amount\":100,\"currency\":\"INR\"}");
        assertThatThrownBy(() -> client.createOrder(85_800, "ECR-7K3M9QXD", UUID.randomUUID()))
                .isInstanceOf(RazorpayException.class);

        RAZORPAY.answerOrdersWith(
                "{\"id\":\"../v1/refunds\",\"amount\":85800,\"currency\":\"INR\"}");
        assertThatThrownBy(() -> client.createOrder(85_800, "ECR-7K3M9QXD", UUID.randomUUID()))
                .isInstanceOf(RazorpayException.class);

        RAZORPAY.answerOrdersWith("not json");
        assertThatThrownBy(() -> client.createOrder(85_800, "ECR-7K3M9QXD", UUID.randomUUID()))
                .isInstanceOf(RazorpayException.class);
    }

    @Test
    void anErrorNamesTheStatusButNotTheAnswer() {
        RAZORPAY.failWith(401);

        assertThatThrownBy(() -> client.createOrder(85_800, "ECR-7K3M9QXD", UUID.randomUUID()))
                .isInstanceOf(RazorpayException.class)
                .hasMessage("Razorpay create order failed with status 401")
                .satisfies(
                        failure ->
                                assertThat(((RazorpayException) failure).status()).isEqualTo(401));
        // A POST is not repeated.
        assertThat(RAZORPAY.received()).hasSize(1);
    }

    @Test
    void aSlowRazorpayTimesOut() {
        RazorpayClient impatient = client(Duration.ofMillis(200));
        RAZORPAY.delay(Duration.ofMillis(1500));

        assertThatThrownBy(() -> impatient.createOrder(100, "ECR-7K3M9QXD", UUID.randomUUID()))
                .isInstanceOf(RazorpayException.class)
                .hasMessageStartingWith("Razorpay create order failed: no answer")
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain("127.0.0.1"));
    }

    @Test
    void refundsWithAKeyThatMakesARetrySafe() {
        String first = client.refund("pay_R1", 85_800, "booking-not-payable");
        client.refund("pay_R1", 85_800, "booking-not-payable");

        assertThat(first).startsWith("rfnd_Fake");
        var sent = RAZORPAY.received("POST", "/v1/payments/pay_R1/refund");
        assertThat(sent).hasSize(2);
        assertThat(sent)
                .extracting(request -> request.header(RazorpayClient.IDEMPOTENCY_HEADER))
                .containsOnly("ecr-refund-pay_R1-85800");
        assertThat(RazorpayClient.idempotencyKey("pay_R1", 85_800)).hasSizeGreaterThan(10);
        JsonNode body = JSON.readTree(sent.getFirst().body());
        assertThat(body.get("amount").asLong()).isEqualTo(85_800);
        assertThat(body.get("speed").asString()).isEqualTo("normal");
    }

    @Test
    void refusesIdsThatAreNotRazorpayIds() {
        assertThatThrownBy(() -> client.refund("../orders", 100, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchPayment("pay_1/../../v1/orders"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(RAZORPAY.received()).isEmpty();
    }

    @Test
    void readsAPaymentForReconciliation() {
        RAZORPAY.answerPaymentsWith(
                "{\"id\":\"pay_F1\",\"order_id\":\"order_F1\",\"amount\":85800,"
                        + "\"currency\":\"INR\",\"status\":\"captured\",\"method\":\"upi\","
                        + "\"vpa\":\"someone@okaxis\"}");

        RazorpayClient.RazorpayPayment payment = client.fetchPayment("pay_F1");

        assertThat(payment)
                .isEqualTo(
                        new RazorpayClient.RazorpayPayment(
                                "pay_F1", "order_F1", 85_800, "INR", "captured", "upi"));
        assertThat(payment.toString()).doesNotContain("okaxis");
        assertThat(RAZORPAY.received("GET", "/v1/payments/pay_F1")).hasSize(1);
    }
}
