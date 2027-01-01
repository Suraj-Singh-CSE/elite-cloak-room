package com.elitecloakroom.api.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.LoginSessionRepository;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.otp.OtpDeliveryException;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.VerifiedPhoneTickets;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** "Forgot password" (B4) over real HTTP, with a real PostgreSQL and Redis. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "WEB_ORIGIN=https://www.example.com",
            "app.account.minimum-answer-time=200ms"
        })
@Import({TestClockConfiguration.class, CapturingOtpSender.Config.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class ForgotPasswordTest {

    private static final String PHONE = "+919876543210";
    private static final String EMAIL = "asha@example.com";
    private static final String UNKNOWN_PHONE = "9123456780";
    private static final String OLD = "Old-pass-1";
    private static final String NEW = "New-pass-2";
    private static final Duration MINIMUM = Duration.ofMillis(200);

    @LocalServerPort private int port;
    @Autowired private UserAccountRepository users;
    @Autowired private SessionService sessions;
    @Autowired private LoginSessionRepository sessionRows;
    @Autowired private PasswordHasher hasher;
    @Autowired private VerifiedPhoneTickets tickets;
    @Autowired private CapturingOtpSender sender;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JsonMapper jsonMapper;
    @MockitoSpyBean private SecurityAlerts alerts;

    private Http http;
    private UserAccount user;
    private final List<String> secrets = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        sender.clear();
        http = new Http(port, jsonMapper);
        user = new UserAccount("Asha Kumar", PHONE, clock.instant());
        user.changePasswordHash(hasher.hash(OLD), clock.instant());
        user.changeEmail("Asha@Example.com", clock.instant());
        user = users.save(user);
        secrets.clear();
        secrets.addAll(List.of(OLD, NEW));
        Mockito.reset(alerts);
    }

    // --- Asking for a code -------------------------------------------------------------------

    @Test
    void aKnownAndAnUnknownNumberGetTheSameAnswer() throws Exception {
        var known = timed(() -> http.send(request("98765 43210")));
        var unknown = timed(() -> http.send(request(UNKNOWN_PHONE)));

        assertThat(known.response.statusCode()).isEqualTo(202);
        assertThat(unknown.response.statusCode()).isEqualTo(202);
        JsonNode knownBody = http.json(known.response);
        JsonNode unknownBody = http.json(unknown.response);
        assertThat(knownBody.propertyNames())
                .containsExactlyInAnyOrder("codeSentTo", "resendAfter", "validFor");
        assertThat(knownBody.get("codeSentTo").asString()).isEqualTo("+91********10");
        assertThat(unknownBody.get("codeSentTo").asString()).isEqualTo("+91********80");
        assertThat(withoutCodeSentTo(knownBody)).isEqualTo(withoutCodeSentTo(unknownBody));
        assertThat(knownBody.get("resendAfter").asLong()).isEqualTo(30);
        assertThat(knownBody.get("validFor").asLong()).isEqualTo(300);
        assertThat(headersOf(known.response)).isEqualTo(headersOf(unknown.response));

        // Only the account gets an SMS.
        assertThat(sender.sent()).hasSize(1);
        assertThat(sender.sent().getFirst().phone().e164()).isEqualTo(PHONE);
        assertThat(sender.sent().getFirst().purpose()).isEqualTo(OtpPurpose.RESET_PASSWORD);

        // Both take at least the minimum time, so the time does not tell them apart.
        assertThat(known.took).isGreaterThanOrEqualTo(MINIMUM);
        assertThat(unknown.took).isGreaterThanOrEqualTo(MINIMUM);
    }

    @Test
    void anEmailAddressSendsTheCodeToThePhoneOfItsAccount() throws Exception {
        var known = http.send(request("  ASHA@example.com "));
        var unknown = http.send(request("nobody@example.com"));

        assertThat(known.statusCode()).isEqualTo(202);
        assertThat(unknown.statusCode()).isEqualTo(202);
        // The number of the account is not shown for an email address.
        assertThat(http.json(known)).isEqualTo(http.json(unknown));
        assertThat(http.json(known).get("codeSentTo").isNull()).isTrue();
        assertThat(sender.sent()).extracting(sent -> sent.phone().e164()).containsExactly(PHONE);

        // The code works with the email address and with the number.
        var verified = http.send(verify(EMAIL, sender.lastCode()));
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
    }

    @Test
    void anAccountThatIsNotActiveGetsNoCode() throws Exception {
        UserAccount stored = users.findById(user.getId()).orElseThrow();
        stored.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(stored);

        var response = http.send(request(PHONE));

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(sender.sent()).isEmpty();
    }

    @Test
    void aFailedSmsLooksLikeASentOne(CapturedOutput output) throws Exception {
        sender.failure = new OtpDeliveryException(new IllegalStateException("provider down"));

        var response = http.send(request(PHONE));

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(output.toString()).contains("Reset code could not be delivered");
    }

    @Test
    void askingAgainTooSoonIsLimitedForKnownAndUnknownAlike() throws Exception {
        for (String identifier : List.of(PHONE, UNKNOWN_PHONE, EMAIL, "nobody@example.com")) {
            assertThat(http.send(request(identifier)).statusCode()).isEqualTo(202);
            var again = http.send(request(identifier));
            http.assertProblem(again, 429, "too-many-attempts", secrets);
            assertThat(Long.parseLong(Http.header(again, "Retry-After"))).isBetween(1L, 30L);
        }
        // The number and the email address lead to the same phone: the OTP service sends one code
        // per 30 seconds to it, and its refusal still gets the same 202.
        assertThat(sender.sent()).hasSize(1);
    }

    @Test
    void oneAddressCanAskForTwentyCodesAnHour() throws Exception {
        for (int i = 0; i < 20; i++) {
            var response = http.send(request("91234567" + String.format("%02d", i)));
            assertThat(response.statusCode()).as("request %d", i).isEqualTo(202);
        }
        var refused = http.send(request(PHONE));
        http.assertProblem(refused, 429, "too-many-attempts", secrets);
        assertThat(Long.parseLong(Http.header(refused, "Retry-After"))).isPositive();
        assertThat(sender.sent()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12345", "not a number", "a@b", "@example.com"})
    void anIdentifierThatIsNeitherIsRefused(String identifier) throws Exception {
        var response = http.send(request(identifier));
        JsonNode body = http.assertProblem(response, 400, "identifier-invalid", secrets);
        if (!identifier.isEmpty()) {
            assertThat(response.body()).doesNotContain(identifier);
        }
        assertThat(body.get("detail").asString())
                .isEqualTo("Enter a mobile number or an email address.");
    }

    // --- Checking the code -------------------------------------------------------------------

    @Test
    void aWrongCodeAMissingCodeAndNoAccountGetTheSameAnswer() throws Exception {
        List<HttpResponse<String>> answers = new ArrayList<>();
        // No code was asked for yet.
        answers.add(http.send(verify(PHONE, "123456")));
        answers.add(http.send(verify(UNKNOWN_PHONE, "123456")));
        answers.add(http.send(verify("nobody@example.com", "123456")));
        http.send(request(PHONE));
        String code = sender.lastCode();
        secrets.add(code);
        answers.add(http.send(verify(PHONE, wrong(code))));
        answers.add(http.send(verify(EMAIL, wrong(code))));
        answers.add(http.send(verify(PHONE, "abc")));

        Set<JsonNode> bodies = new java.util.HashSet<>();
        for (HttpResponse<String> answer : answers) {
            JsonNode body = http.assertProblem(answer, 400, "code-not-accepted", secrets);
            assertThat(body.get("detail").asString())
                    .isEqualTo("The code is wrong or has expired.");
            ObjectNode comparable = ((ObjectNode) body).deepCopy();
            comparable.remove(List.of("requestId", "instance"));
            bodies.add(comparable);
        }
        assertThat(bodies).hasSize(1);
        assertThat(bodies.iterator().next().has("attemptsLeft")).isFalse();
    }

    @Test
    void checkingIsLimitedPerNumber() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(http.send(verify(UNKNOWN_PHONE, "123456")).statusCode()).isEqualTo(400);
        }
        var refused = http.send(verify(UNKNOWN_PHONE, "123456"));
        http.assertProblem(refused, 429, "too-many-attempts", secrets);
        assertThat(Long.parseLong(Http.header(refused, "Retry-After"))).isPositive();
        // Another number from the same address still works.
        assertThat(http.send(verify(PHONE, "123456")).statusCode()).isEqualTo(400);
    }

    /**
     * The limits of the OTP service are shared with login and sign-up. A request or a check without
     * an account must count in them as one with an account does, or the next login from the same
     * address (or for the same number) would tell the two apart.
     */
    @Test
    void withoutAnAccountTheSharedLimitsOfTheOtpServiceCountTheSame() throws Exception {
        assertThat(limitsCountedBy(request(PHONE)))
                .isEqualTo(limitsCountedBy(request(UNKNOWN_PHONE)));
        assertThat(limitsCountedBy(request(PHONE)))
                .contains("otp-ip-hour", "otp-phone-hour", "otp-phone-day", "otp:cooldown");
        // An email address leads to the phone of its account, which has limits of its own; the
        // limit per address counts for both.
        assertThat(limitsCountedBy(request(EMAIL))).contains("otp-ip-hour");
        assertThat(limitsCountedBy(request("nobody@example.com"))).contains("otp-ip-hour");
        assertThat(limitsCountedBy(verify(EMAIL, "000000"))).contains("otp-verify-ip-hour");
        assertThat(limitsCountedBy(verify("nobody@example.com", "000000")))
                .contains("otp-verify-ip-hour");
    }

    // --- The whole flow ----------------------------------------------------------------------

    @Test
    void aResetSetsTheNewPasswordEndsEveryLoginAndTheCoolDown(CapturedOutput output)
            throws Exception {
        IssuedTokens phone = remember(sessions.create(user, "phone", null));
        IssuedTokens laptop = remember(sessions.create(user, "laptop", null));
        jdbc.sql("update users set failed_login_count = 5, locked_until = :until where id = :id")
                .param("until", Timestamp.from(clock.instant().plus(Duration.ofMinutes(15))))
                .param("id", user.getId())
                .update();

        assertThat(http.send(request(PHONE)).statusCode()).isEqualTo(202);
        String code = sender.lastCode();
        secrets.add(code);
        var verified = http.send(verify("98765-43210", code));
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        JsonNode ticketBody = http.json(verified);
        assertThat(ticketBody.propertyNames()).containsExactlyInAnyOrder("ticket", "validFor");
        assertThat(ticketBody.get("validFor").asLong()).isEqualTo(600);
        String ticket = ticketBody.get("ticket").asString();
        assertThat(ticket).matches("[A-Za-z0-9_-]{43}");
        secrets.add(ticket);
        clock.advance(Duration.ofMinutes(2));

        var reset = http.send(reset(ticket, NEW));

        assertThat(reset.statusCode()).as(reset.body()).isEqualTo(204);
        assertThat(reset.body()).isEmpty();
        // Not logged in: no cookie and no token.
        assertThat(reset.headers().firstValue("Set-Cookie")).isEmpty();

        UserAccount stored = users.findById(user.getId()).orElseThrow();
        assertThat(hasher.matches(NEW, stored.getPasswordHash())).isTrue();
        assertThat(stored.getPasswordChangedAt()).isEqualTo(clock.instant());
        assertThat(stored.getFailedLoginCount()).isZero();
        assertThat(stored.getLockedUntil()).isNull();
        for (IssuedTokens login : List.of(phone, laptop)) {
            var session = sessionRows.findById(login.sessionId()).orElseThrow();
            assertThat(session.getRevokeReason()).isEqualTo(RevokeReason.PASSWORD_CHANGED);
        }

        String detail =
                jdbc.sql("select detail::text from audit_events where type = 'PASSWORD_CHANGED'")
                        .query(String.class)
                        .single();
        JsonNode audit = jsonMapper.readTree(detail);
        assertThat(audit.get("method").asString()).isEqualTo("reset");
        assertThat(audit.get("sessionsEnded").asInt()).isEqualTo(2);
        Mockito.verify(alerts).passwordChanged(user.getId(), SecurityAlerts.PasswordChange.RESET);

        // The code and the ticket work once.
        http.assertProblem(
                http.send(reset(ticket, "Other-pass-3")), 400, "verification-expired", secrets);
        http.assertProblem(http.send(verify(PHONE, code)), 400, "code-not-accepted", secrets);
        assertThat(
                        hasher.matches(
                                NEW, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();

        String everything =
                output.toString()
                        + jdbc.sql("select string_agg(detail::text, ' ') from audit_events")
                                .query(String.class)
                                .single();
        for (String secret : secrets) {
            assertThat(everything).doesNotContain(secret);
        }
        assertThat(everything).doesNotContain("$argon2id$", PHONE, "9876543210");
    }

    @Test
    void anAccountWithoutAPasswordSetsOneWithAReset() throws Exception {
        UserAccount otpOnly =
                users.save(new UserAccount("Ravi Das", "+919123456780", clock.instant()));

        var reset = http.send(reset(ticketFor("+919123456780"), NEW));

        assertThat(reset.statusCode()).isEqualTo(204);
        assertThat(
                        hasher.matches(
                                NEW,
                                users.findById(otpOnly.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    // --- Tickets -----------------------------------------------------------------------------

    @Test
    void aBrokenRuleKeepsTheTicket() throws Exception {
        String ticket = ticketFor(PHONE);

        JsonNode same =
                http.assertProblem(http.send(reset(ticket, OLD)), 422, "password-rules", secrets);
        assertThat(same.get("problems").get(0).get("reason").asString()).isEqualTo("same-as-old");
        JsonNode weak =
                http.assertProblem(
                        http.send(reset(ticket, "password")), 422, "password-rules", secrets);
        assertThat(weak.get("problems")).hasSize(2);

        assertThat(http.send(reset(ticket, NEW)).statusCode()).isEqualTo(204);
    }

    @Test
    void anExpiredTicketDoesNotWork() throws Exception {
        String ticket = ticketFor(PHONE);
        String key = redis.keys(TestRedis.PREFIX + "ticket:*").iterator().next();
        redis.expire(key, Duration.ofMillis(300));
        Thread.sleep(500);

        http.assertProblem(http.send(reset(ticket, NEW)), 400, "verification-expired", secrets);
        assertThat(
                        hasher.matches(
                                OLD, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    @Test
    void aTicketOfAnotherPurposeDoesNotWork() throws Exception {
        String signUp = tickets.issue(PhoneNumber.parse(PHONE), OtpPurpose.SIGN_UP).value();
        secrets.add(signUp);

        http.assertProblem(http.send(reset(signUp, NEW)), 400, "verification-expired", secrets);
        assertThat(
                        hasher.matches(
                                OLD, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    @Test
    void redisHoldsNeitherTheTicketNorThePhone() throws Exception {
        String ticket = ticketFor(PHONE);

        Set<String> keys = redis.keys(TestRedis.PREFIX + "ticket:*");
        assertThat(keys).hasSize(1);
        String key = keys.iterator().next();
        String value = redis.opsForValue().get(key);
        assertThat(key).doesNotContain(ticket);
        assertThat(value).doesNotContain(ticket).doesNotContain("9876543210");
        Long ttl = redis.getExpire(key);
        assertThat(ttl).isBetween(590L, 600L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "a/b+c"})
    void anUnknownOrBadlyFormedTicketIsRefused(String ticket) throws Exception {
        http.assertProblem(http.send(reset(ticket, NEW)), 400, "verification-expired", secrets);
    }

    @Test
    void aTicketWorksOnceEvenAtTheSameMoment() throws Exception {
        String ticket = ticketFor(PHONE);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String password = "Parallel-" + i + "!";
                secrets.add(password);
                calls.add(() -> http.send(reset(ticket, password)).statusCode());
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(calls)) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsOnlyOnce(204);
            assertThat(statuses).filteredOn(status -> status != 204).containsOnly(400);
        } finally {
            pool.shutdownNow();
        }
        assertThat(
                        jdbc.sql(
                                        "select count(*) from audit_events"
                                                + " where type = 'PASSWORD_CHANGED'")
                                .query(Long.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void aTicketOfAnAccountThatWasDisabledSinceDoesNotWork() throws Exception {
        String ticket = ticketFor(PHONE);
        UserAccount stored = users.findById(user.getId()).orElseThrow();
        stored.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(stored);

        http.assertProblem(http.send(reset(ticket, NEW)), 400, "verification-expired", secrets);
    }

    @Test
    void resettingIsLimitedPerAddress() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertThat(http.send(reset("unknown", NEW)).statusCode()).isEqualTo(400);
        }
        var refused = http.send(reset(ticketFor(PHONE), NEW));
        http.assertProblem(refused, 429, "too-many-attempts", secrets);
        assertThat(
                        hasher.matches(
                                OLD, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    // --- CSRF --------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"", "https://evil.example", "http://www.example.com", "null"})
    void onlyTheWebsiteMayCallThem(String origin) throws Exception {
        String ticket = ticketFor(PHONE);
        List<HttpRequest.Builder> requests =
                List.of(
                        http.post(ForgotPasswordController.REQUEST, Map.of("identifier", PHONE)),
                        http.post(
                                ForgotPasswordController.VERIFY,
                                Map.of("identifier", PHONE, "code", "123456")),
                        http.post(
                                ForgotPasswordController.RESET,
                                Map.of("ticket", ticket, "newPassword", NEW)));
        for (HttpRequest.Builder request : requests) {
            if (!origin.isEmpty()) {
                request.header("Origin", origin);
            }
            http.assertProblem(http.send(request), 403, null, secrets);
        }
        assertThat(sender.sent()).isEmpty();
        assertThat(http.send(reset(ticket, NEW)).statusCode()).isEqualTo(204);
    }

    @Test
    void anOldAccessTokenSentAlongIsIgnored() throws Exception {
        var response =
                http.send(request(PHONE).header("Authorization", "Bearer expired.or.broken"));
        assertThat(response.statusCode()).isEqualTo(202);
    }

    // --- Helpers -----------------------------------------------------------------------------

    private record Timed(HttpResponse<String> response, Duration took) {}

    private static Timed timed(Callable<HttpResponse<String>> call) throws Exception {
        long started = System.nanoTime();
        HttpResponse<String> response = call.call();
        return new Timed(response, Duration.ofNanos(System.nanoTime() - started));
    }

    private static JsonNode withoutCodeSentTo(JsonNode body) {
        ObjectNode copy = ((ObjectNode) body).deepCopy();
        copy.remove("codeSentTo");
        return copy;
    }

    /** The headers that could differ between two answers, without the ones that always do. */
    private static Map<String, List<String>> headersOf(HttpResponse<?> response) {
        Map<String, List<String>> headers = new java.util.TreeMap<>(response.headers().map());
        headers.keySet().removeAll(Set.of("x-request-id", "date", "content-length"));
        return headers;
    }

    private String ticketFor(String phone) {
        String ticket =
                tickets.issue(
                                PhoneNumber.parse(phone),
                                OtpPurpose.RESET_PASSWORD,
                                Duration.ofMinutes(10))
                        .value();
        secrets.add(ticket);
        return ticket;
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private IssuedTokens remember(IssuedTokens tokens) {
        secrets.add(tokens.refreshToken());
        secrets.add(tokens.accessToken().value());
        return tokens;
    }

    /** The limits (and the OTP cooldown) that one request counts in, from a clean Redis. */
    private Set<String> limitsCountedBy(HttpRequest.Builder call) throws Exception {
        TestRedis.deleteTestKeys(redis);
        http.send(call);
        Set<String> counted = new java.util.TreeSet<>();
        for (String key : redis.keys(TestRedis.PREFIX + "*")) {
            String[] parts = key.substring(TestRedis.PREFIX.length()).split(":");
            if (parts[0].equals("rl")) {
                counted.add(parts[1]);
            } else if (parts[0].equals("otp") && parts[1].equals("cooldown")) {
                counted.add("otp:cooldown");
            }
        }
        return counted;
    }

    private HttpRequest.Builder request(String identifier) {
        return fromWebsite(
                http.post(ForgotPasswordController.REQUEST, Map.of("identifier", identifier)));
    }

    private HttpRequest.Builder verify(String identifier, String code) {
        return fromWebsite(
                http.post(
                        ForgotPasswordController.VERIFY,
                        Map.of("identifier", identifier, "code", code)));
    }

    private HttpRequest.Builder reset(String ticket, String password) {
        return fromWebsite(
                http.post(
                        ForgotPasswordController.RESET,
                        Map.of("ticket", ticket, "newPassword", password)));
    }

    private static HttpRequest.Builder fromWebsite(HttpRequest.Builder request) {
        return request.header("Origin", Http.WEBSITE);
    }
}
