package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.SessionService;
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
import java.time.LocalDate;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The booking and address addresses over real HTTP, with PostgreSQL and Redis. The clock says 1
 * January 2027, 15:30 in India, so the first free pick-up date is 3 January.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "app.booking.writes-per-user-per-minute=40",
            "app.booking.reads-per-user-per-minute=40"
        })
@Import(TestClockConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
public abstract class BookingApiTestSupport {

    public static final LocalDate TODAY = LocalDate.of(2027, 1, 1);
    public static final LocalDate FIRST_FREE = TODAY.plusDays(2);

    /** Personal data in a saved address and a note: never in a log. */
    public static final String HOSTEL = "Secret Boys Hostel 6";

    public static final String ROOM = "R-218";
    public static final String NOTE = "Mattress is double-size, call Asha";

    @LocalServerPort protected int port;
    @Autowired protected UserAccountRepository users;
    @Autowired protected SessionService sessions;
    @Autowired protected BookingRepository bookings;
    @Autowired protected MutableClock clock;
    @Autowired protected JdbcClient jdbc;
    @Autowired protected StringRedisTemplate redis;
    @Autowired protected JsonMapper jsonMapper;
    @Autowired protected BookingExpiry expiry;

    protected final HttpClient http = HttpClient.newHttpClient();
    protected UserAccount student;
    protected String token;

    @BeforeEach
    void setUpBookingApi() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        student = BookingRows.user(users, clock.instant());
        token = accessToken(student);
    }

    protected String accessToken(UserAccount user) {
        return sessions.create(user, "test", null).accessToken().value();
    }

    protected UserAccount otherStudent() {
        return BookingRows.user(users, clock.instant());
    }

    // --- HTTP ------------------------------------------------------------------------------------

    protected HttpResponse<String> call(String method, String path, Object body, String bearer)
            throws IOException, InterruptedException {
        HttpRequest.BodyPublisher publisher =
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(
                                body instanceof String text
                                        ? text
                                        : jsonMapper.writeValueAsString(body),
                                StandardCharsets.UTF_8);
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .method(method, publisher);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected HttpResponse<String> call(String method, String path, Object body)
            throws IOException, InterruptedException {
        return call(method, path, body, token);
    }

    protected JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }

    protected JsonNode ok(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return json(response);
    }

    /** A problem answer with this status and, if not null, this reason. */
    protected JsonNode assertProblem(HttpResponse<String> response, int status, String reason) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/problem+json");
        JsonNode body = json(response);
        if (reason == null) {
            assertThat(body.has("reason")).as(response.body()).isFalse();
        } else {
            assertThat(body.path("reason").asString()).as(response.body()).isEqualTo(reason);
        }
        return body;
    }

    // --- Steps of the flow -----------------------------------------------------------------------

    protected Map<String, Object> hostelAddress() {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("kind", "HOSTEL");
        address.put("locationId", "lpu");
        address.put("hostel", HOSTEL);
        address.put("room", ROOM);
        address.put("landmark", "Near the mess");
        return address;
    }

    protected UUID saveAddress(String bearer) throws Exception {
        return UUID.fromString(
                ok(call("POST", "/api/v1/addresses", hostelAddress(), bearer), 201)
                        .get("id")
                        .asString());
    }

    protected JsonNode createDraft(String bearer) throws Exception {
        return ok(
                call(
                        "POST",
                        "/api/v1/bookings",
                        Map.of("plan", "BASIC", "locationId", "lpu"),
                        bearer),
                201);
    }

    protected JsonNode createDraft() throws Exception {
        return createDraft(token);
    }

    protected static String id(JsonNode booking) {
        return booking.get("id").asString();
    }

    protected static long version(JsonNode booking) {
        return booking.get("version").asLong();
    }

    protected static Map<String, Object> visit(LocalDate date, String slotId, UUID addressId) {
        return Map.of("date", date.toString(), "slotId", slotId, "addressId", addressId.toString());
    }

    protected HttpResponse<String> patch(
            JsonNode booking, Map<String, Object> changes, String bearer) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(changes);
        body.putIfAbsent("version", version(booking));
        return call("PATCH", "/api/v1/bookings/" + id(booking), body, bearer);
    }

    protected HttpResponse<String> patch(JsonNode booking, Map<String, Object> changes)
            throws Exception {
        return patch(booking, changes, token);
    }

    protected HttpResponse<String> quote(JsonNode booking, String bearer) throws Exception {
        return call(
                "POST",
                "/api/v1/bookings/" + id(booking) + "/quote",
                Map.of("version", version(booking)),
                bearer);
    }

    protected HttpResponse<String> quote(JsonNode booking) throws Exception {
        return quote(booking, token);
    }

    protected HttpResponse<String> cancel(JsonNode booking) throws Exception {
        return call(
                "POST",
                "/api/v1/bookings/" + id(booking) + "/cancel",
                Map.of("version", version(booking)));
    }

    /** A draft with a pick-up on {@code date} in {@code slotId}, at a new saved address. */
    protected JsonNode draftWithPickup(LocalDate date, String slotId, String bearer)
            throws Exception {
        UUID address = saveAddress(bearer);
        JsonNode draft = createDraft(bearer);
        return ok(patch(draft, Map.of("pickup", visit(date, slotId, address)), bearer), 200);
    }

    protected JsonNode draftWithPickup(LocalDate date, String slotId) throws Exception {
        return draftWithPickup(date, slotId, token);
    }

    /** A booking priced and waiting for payment, with a pick-up on the first free date. */
    protected JsonNode awaitingPayment() throws Exception {
        return ok(quote(draftWithPickup(FIRST_FREE, "morning")), 200);
    }

    // --- The database ----------------------------------------------------------------------------

    protected int reserved(String kind, LocalDate date, String slotId) {
        return jdbc.sql(
                        "select coalesce(max(reserved), 0) from visit_slot_counters"
                                + " where kind = :kind and visit_date = :date and slot_id = :slot")
                .param("kind", kind)
                .param("date", date)
                .param("slot", slotId)
                .query(Integer.class)
                .single();
    }

    protected void fill(String kind, LocalDate date, String slotId, int reserved) {
        jdbc.sql(
                        "insert into visit_slot_counters (kind, visit_date, slot_id, reserved)"
                                + " values (:kind, :date, :slot, :reserved)"
                                + " on conflict (kind, visit_date, slot_id)"
                                + " do update set reserved = excluded.reserved")
                .param("kind", kind)
                .param("date", date)
                .param("slot", slotId)
                .param("reserved", reserved)
                .update();
    }

    protected Booking reload(JsonNode booking) {
        return bookings.findForSystemById(UUID.fromString(id(booking))).orElseThrow();
    }

    protected int priceLines(JsonNode booking) {
        return jdbc.sql("select count(*) from booking_price_lines where booking_id = :id")
                .param("id", UUID.fromString(id(booking)))
                .query(Integer.class)
                .single();
    }

    protected List<String> auditTypes() {
        return jdbc.sql("select type from audit_events order by id").query(String.class).list();
    }

    protected List<JsonNode> auditDetails(String type) {
        return jdbc
                .sql("select detail::text from audit_events where type = :type order by id")
                .param("type", type)
                .query(String.class)
                .list()
                .stream()
                .map(jsonMapper::readTree)
                .toList();
    }

    // --- Threads ---------------------------------------------------------------------------------

    public interface Call {
        Integer run(int index) throws Exception;
    }

    /** Runs the calls at the same moment and gives their statuses in order. */
    public static List<Integer> together(int threads, Call call) throws Exception {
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
}
