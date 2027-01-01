package com.elitecloakroom.api.availability;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitSlotCounterRepository;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/v1/availability} over real HTTP. The clock says 1 January 2027, 15:30 in India.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "app.booking.availability-per-user-per-minute=30")
@Import(TestClockConfiguration.class)
class AvailabilityEndpointTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    @LocalServerPort private int port;
    @Autowired private UserAccountRepository users;
    @Autowired private SessionService sessions;
    @Autowired private VisitSlotCounterRepository counters;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JsonMapper jsonMapper;

    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        token = login("+919876543210");
    }

    @Test
    void needsALogin() throws Exception {
        HttpResponse<String> anonymous =
                client.send(
                        HttpRequest.newBuilder(uri("kind=PICKUP&from=2027-01-01&to=2027-01-31"))
                                .GET()
                                .build(),
                        BodyHandlers.ofString());
        assertThat(anonymous.statusCode()).isEqualTo(401);
        assertThat(anonymous.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(anonymous.body()).doesNotContain("AVAILABLE");

        HttpResponse<String> badToken =
                client.send(
                        HttpRequest.newBuilder(uri("kind=PICKUP&from=2027-01-01&to=2027-01-31"))
                                .header("Authorization", "Bearer not-a-token")
                                .GET()
                                .build(),
                        BodyHandlers.ofString());
        assertThat(badToken.statusCode()).isEqualTo(401);
    }

    @Test
    void answersTheCalendarOfTheMonthForAPickUp() throws Exception {
        LocalDate busy = LocalDate.of(2027, 1, 5);
        take(busy, "morning", 10);
        take(busy, "midday", 7);
        take(busy, "afternoon", 6);

        HttpResponse<String> response = get("kind=PICKUP&from=2027-01-01&to=2027-01-31");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/json"));
        assertThat(response.headers().firstValue("Cache-Control"))
                .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.get("kind").asString()).isEqualTo("PICKUP");
        assertThat(body.get("timeZone").asString()).isEqualTo("Asia/Kolkata");
        assertThat(body.get("today").asString()).isEqualTo("2027-01-01");
        assertThat(body.get("from").asString()).isEqualTo("2027-01-01");
        assertThat(body.get("to").asString()).isEqualTo("2027-01-31");
        assertThat(body.get("pickupDate").isNull()).isTrue();
        assertThat(body.get("firstDate").asString()).isEqualTo("2027-01-03");
        assertThat(body.get("lastDate").asString()).isEqualTo("2027-04-01");
        assertThat(body.get("includedUntil").isNull()).isTrue();
        assertThat(body.get("timeSlots")).hasSize(4);
        assertThat(body.get("timeSlots").get(0).get("id").asString()).isEqualTo("morning");
        assertThat(body.get("timeSlots").get(0).get("start").asString()).isEqualTo("09:00");
        assertThat(body.get("timeSlots").get(0).get("end").asString()).isEqualTo("11:00");

        JsonNode dates = body.get("dates");
        assertThat(dates).hasSize(31);
        JsonNode today = dates.get(0);
        assertThat(today.get("date").asString()).isEqualTo("2027-01-01");
        assertThat(today.get("state").asString()).isEqualTo("TOO_SOON");
        assertThat(today.get("daysAhead").asInt()).isZero();
        assertThat(today.get("notice").asString()).isEqualTo("SAME_DAY");
        assertThat(today.get("sameDay").asBoolean()).isTrue();
        assertThat(today.get("tooSoon").asBoolean()).isTrue();
        assertThat(today.get("closed").asBoolean()).isFalse();
        assertThat(today.get("insideIncludedDays").isNull()).isTrue();
        assertThat(today.get("extraWeeks").isNull()).isTrue();

        JsonNode tomorrow = dates.get(1);
        assertThat(tomorrow.get("notice").asString()).isEqualTo("SHORT_NOTICE");
        assertThat(tomorrow.get("sameDay").asBoolean()).isFalse();
        assertThat(states(tomorrow)).containsOnly("TOO_SOON");

        JsonNode free = dates.get(2);
        assertThat(free.get("state").asString()).isEqualTo("AVAILABLE");
        assertThat(free.get("notice").asString()).isEqualTo("FREE");
        assertThat(states(free)).containsOnly("AVAILABLE");

        // 10 of 10 taken: full. 7 taken, 3 left: few left. 6 taken, 4 left: available.
        JsonNode busyDay = dates.get(4);
        assertThat(busyDay.get("date").asString()).isEqualTo("2027-01-05");
        assertThat(busyDay.get("state").asString()).isEqualTo("AVAILABLE");
        assertThat(states(busyDay)).containsExactly("FULL", "FEW_LEFT", "AVAILABLE", "AVAILABLE");
        assertThat(busyDay.get("slots").get(0).get("id").asString()).isEqualTo("morning");
    }

    @Test
    void neverShowsExactCounts() throws Exception {
        LocalDate date = LocalDate.of(2027, 1, 6);
        take(date, "morning", 9);
        take(date, "midday", 9);
        take(date, "afternoon", 9);
        take(date, "evening", 8);

        HttpResponse<String> response = get("kind=PICKUP&from=2027-01-06&to=2027-01-06");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode day = jsonMapper.readTree(response.body()).get("dates").get(0);
        // Every slot has a few places left: the date says so too.
        assertThat(day.get("state").asString()).isEqualTo("FEW_LEFT");
        assertThat(states(day)).containsOnly("FEW_LEFT");
        for (JsonNode slot : day.get("slots")) {
            assertThat(slot.propertyNames()).containsExactlyInAnyOrder("id", "state");
        }
        assertThat(response.body())
                .doesNotContain("reserved")
                .doesNotContain("remaining")
                .doesNotContain("capacity");
    }

    @Test
    void answersTheReturnCalendarWithTheStorageFacts() throws Exception {
        HttpResponse<String> response =
                get("kind=RETURN&from=2027-03-01&to=2027-03-31&pickupDate=2027-01-10");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.get("kind").asString()).isEqualTo("RETURN");
        assertThat(body.get("pickupDate").asString()).isEqualTo("2027-01-10");
        assertThat(body.get("firstDate").asString()).isEqualTo("2027-01-11");
        // 60 days from 10 January, that day included: up to 10 March.
        assertThat(body.get("includedUntil").asString()).isEqualTo("2027-03-10");
        assertThat(body.get("lastDate").asString())
                .isEqualTo(LocalDate.of(2027, 3, 10).plusWeeks(16).toString());

        JsonNode dates = body.get("dates");
        JsonNode lastIncluded = dates.get(9);
        assertThat(lastIncluded.get("date").asString()).isEqualTo("2027-03-10");
        assertThat(lastIncluded.get("insideIncludedDays").asBoolean()).isTrue();
        assertThat(lastIncluded.get("extraWeeks").asInt()).isZero();
        JsonNode firstExtra = dates.get(10);
        assertThat(firstExtra.get("insideIncludedDays").asBoolean()).isFalse();
        assertThat(firstExtra.get("extraWeeks").asInt()).isEqualTo(1);
        assertThat(dates.get(17).get("extraWeeks").asInt()).isEqualTo(2);
        assertThat(firstExtra.get("state").asString()).isEqualTo("AVAILABLE");
    }

    @Test
    void aReturnSoonAfterTodayStartsWithTheNoticeRules() throws Exception {
        HttpResponse<String> response =
                get("kind=RETURN&from=2027-01-01&to=2027-01-05&pickupDate=2026-12-20");
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.get("firstDate").asString()).isEqualTo("2027-01-03");
        assertThat(body.get("dates").get(0).get("state").asString()).isEqualTo("TOO_SOON");
        assertThat(body.get("dates").get(2).get("state").asString()).isEqualTo("AVAILABLE");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "from=2027-01-01&to=2027-01-31 | kind",
                "kind=pickup&from=2027-01-01&to=2027-01-31 | kind",
                "kind=STORAGE&from=2027-01-01&to=2027-01-31 | kind",
                "kind=PICKUP&to=2027-01-31 | from",
                "kind=PICKUP&from=2027-1-1&to=2027-01-31 | from",
                "kind=PICKUP&from=2027-02-30&to=2027-03-01 | from",
                "kind=PICKUP&from=tomorrow&to=2027-01-31 | from",
                "kind=PICKUP&from=2027-01-01 | to",
                "kind=PICKUP&from=2027-01-31&to=2027-01-01 | to",
                "kind=PICKUP&from=2027-01-01&to=2027-03-04 | to",
                "kind=PICKUP&from=+999999999-12-31&to=+999999999-12-31 | from",
                "kind=PICKUP&from=2030-01-01&to=2030-01-31 | from",
                "kind=RETURN&from=2027-01-01&to=2027-01-31 | pickupDate",
                "kind=RETURN&from=2027-01-01&to=2027-01-31&pickupDate=soon | pickupDate",
                "kind=PICKUP&from=2027-01-01&to=2027-01-31&pickupDate=2027-01-05 | pickupDate"
            })
    void refusesParametersThatAreNotValid(String query, String field) throws Exception {
        HttpResponse<String> response = get(query);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(
                        type -> assertThat(type).startsWith("application/problem+json"));
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.get("reason").asString()).isEqualTo("invalid");
        assertThat(body.get("requestId").asString()).isNotBlank();
        List<String> fields = new ArrayList<>();
        body.get("errors").forEach(error -> fields.add(error.get("field").asString()));
        assertThat(fields).contains(field);
        // The value that was sent is never repeated.
        assertThat(response.body()).doesNotContain("STORAGE").doesNotContain("tomorrow");
    }

    @Test
    void sixtyTwoDaysIsTheLongestRange() throws Exception {
        assertThat(get("kind=PICKUP&from=2027-01-01&to=2027-03-03").statusCode()).isEqualTo(200);
        assertThat(get("kind=PICKUP&from=2027-01-01&to=2027-03-04").statusCode()).isEqualTo(400);
    }

    @Test
    void limitsTheCallsOfEachUser() throws Exception {
        for (int i = 0; i < 30; i++) {
            assertThat(get("kind=PICKUP&from=2027-01-01&to=2027-01-02").statusCode())
                    .isEqualTo(200);
        }
        HttpResponse<String> limited = get("kind=PICKUP&from=2027-01-01&to=2027-01-02");

        assertThat(limited.statusCode()).isEqualTo(429);
        long retryAfter = Long.parseLong(limited.headers().firstValue("Retry-After").orElseThrow());
        assertThat(retryAfter).isBetween(1L, 60L);
        JsonNode body = jsonMapper.readTree(limited.body());
        assertThat(body.get("reason").asString()).isEqualTo("too-many-attempts");
        assertThat(body.get("retryAfter").asLong()).isEqualTo(retryAfter);
        // Invalid requests count too.
        assertThat(get("kind=nope").statusCode()).isEqualTo(429);

        // Another user has a limit of their own.
        token = login("+919876543211");
        assertThat(get("kind=PICKUP&from=2027-01-01&to=2027-01-02").statusCode()).isEqualTo(200);
    }

    private String login(String phone) {
        UserAccount user = users.save(new UserAccount("Asha Kumar", phone, clock.instant()));
        return sessions.create(user, "test", null).accessToken().value();
    }

    private void take(LocalDate date, String slotId, int places) {
        for (int i = 0; i < places; i++) {
            assertThat(counters.reserve(VisitKind.PICKUP, date, slotId, 10, clock.instant()))
                    .isTrue();
        }
    }

    private static List<String> states(JsonNode date) {
        List<String> states = new ArrayList<>();
        date.get("slots").forEach(slot -> states.add(slot.get("state").asString()));
        return states;
    }

    private URI uri(String query) {
        return URI.create("http://127.0.0.1:" + port + AvailabilityController.PATH + "?" + query);
    }

    private HttpResponse<String> get(String query) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(query))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build(),
                BodyHandlers.ofString());
    }
}
