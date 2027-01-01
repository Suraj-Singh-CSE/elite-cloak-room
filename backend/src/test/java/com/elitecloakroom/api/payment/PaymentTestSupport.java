package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.booking.Booking;
import com.elitecloakroom.api.booking.BookingRepository;
import com.elitecloakroom.api.booking.BookingRows;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the payment tests share: the API on a random port with online payment switched on, fake
 * Razorpay keys (made at run time, so nothing in the repository looks like a key) and {@link
 * FakeRazorpay} instead of api.razorpay.com. One Spring context for all payment tests.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"WEB_ORIGIN=https://www.example.com", "app.payments.start-per-user=5"})
@Import(TestClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
abstract class PaymentTestSupport {

    static final String KEY_ID = "rzp_test_" + "T".repeat(14);
    static final String KEY_SECRET = "TESTKEYSECRET" + "q".repeat(12);
    static final String WEBHOOK_SECRET = "TESTHOOKSECRET" + "z".repeat(18);

    static final FakeRazorpay RAZORPAY = new FakeRazorpay();

    @DynamicPropertySource
    static void razorpay(DynamicPropertyRegistry registry) {
        registry.add("RAZORPAY_KEY_ID", () -> KEY_ID);
        registry.add("RAZORPAY_KEY_SECRET", () -> KEY_SECRET);
        registry.add("RAZORPAY_WEBHOOK_SECRET", () -> WEBHOOK_SECRET);
        registry.add("app.payments.razorpay.base-url", RAZORPAY::baseUrl);
    }

    @AfterAll
    static void forgetRequests() {
        RAZORPAY.reset();
    }

    @LocalServerPort int port;
    @Autowired UserAccountRepository users;
    @Autowired BookingRepository bookings;
    @Autowired PaymentRepository payments;
    @Autowired SessionService sessions;
    @Autowired MutableClock clock;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired JsonMapper jsonMapper;
    @MockitoBean PaymentSwitch onOff;

    final HttpClient http = HttpClient.newHttpClient();
    UserAccount student;

    @BeforeEach
    void setUpPayments() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        RAZORPAY.reset();
        Mockito.when(onOff.isOn()).thenReturn(true);
        student = BookingRows.user(users, clock.instant());
    }

    /** A booking of ₹858 that waits for payment, with a price valid for 15 minutes. */
    Booking awaitingPayment(UserAccount owner) {
        return bookings.save(BookingRows.awaitingPayment(owner, clock.instant()));
    }

    /** An order made for the booking, as {@link PaymentService} would store it. */
    Payment order(Booking booking, long amountPaise) {
        return payments.save(
                new Payment(
                        booking.getId(),
                        "order_T" + UUID.randomUUID().toString().replace("-", ""),
                        amountPaise,
                        clock.instant()));
    }

    String accessToken(UserAccount user) {
        return sessions.create(user, "test", null).accessToken().value();
    }

    HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpRequest.Builder post(String path, String body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    }

    JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }

    Booking reload(Booking booking) {
        return bookings.findForSystemById(booking.getId()).orElseThrow();
    }

    Payment reload(Payment payment) {
        return payments.findForSystemByBookingId(payment.getBookingId()).stream()
                .filter(row -> row.getId().equals(payment.getId()))
                .findFirst()
                .orElseThrow();
    }

    List<String> auditTypes() {
        return jdbc.sql("select type from audit_events order by id").query(String.class).list();
    }

    List<Map<String, Object>> audit(String type) {
        return jdbc.sql(
                        "select user_id, detail::text as detail from audit_events where type = :type"
                                + " order by id")
                .param("type", type)
                .query()
                .listOfRows();
    }

    JsonNode detail(Map<String, Object> auditRow) {
        return jsonMapper.readTree(auditRow.get("detail").toString());
    }

    /** A problem answer with this status and, if not null, this reason. */
    JsonNode assertProblem(HttpResponse<String> response, int status, String reason) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/problem+json");
        JsonNode body = json(response);
        if (reason == null) {
            assertThat(body.has("reason")).isFalse();
        } else {
            assertThat(body.get("reason").asString()).isEqualTo(reason);
        }
        return body;
    }

    /** Every text column of every row of the payment tables and the audit log, as one string. */
    String everythingStored() {
        List<String> rows = new ArrayList<>();
        for (String table : List.of("payments", "payment_webhook_events", "audit_events")) {
            rows.addAll(
                    jdbc.sql("select row_to_json(t)::text from " + table + " t")
                            .query(String.class)
                            .list());
        }
        return String.join("\n", rows);
    }
}
