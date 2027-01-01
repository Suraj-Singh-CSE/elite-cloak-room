package com.elitecloakroom.api.signup;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.auth.LoginSessionRepository;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpSender;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.security.AccessTokens;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The sign-up addresses over real HTTP, with PostgreSQL, Redis and the settings of production. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com")
@Import(SignUpEndpointsTest.Sender.class)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class SignUpEndpointsTest {

    private static final String WEBSITE = "https://www.example.com";

    /** Two numbers with the same last two digits, so their answers can be compared whole. */
    private static final String NEW_PHONE = "98765 43210";

    private static final String REGISTERED_PHONE = "9123456710";
    private static final String PASSWORD = "Luggage#2027";
    private static final String USER_AGENT = "Mozilla/5.0 (sign-up test)";

    private static final Pattern SET_COOKIE =
            Pattern.compile(
                    "__Secure-ecr_refresh=([A-Za-z0-9_-]{43}); Path=/api/v1/auth;"
                            + " Max-Age=(\\d+); Expires=[^;]+ GMT; Secure; HttpOnly;"
                            + " SameSite=Strict");

    /** Keeps the codes in memory instead of sending them. */
    static class CapturingSender implements OtpSender {
        record Sent(PhoneNumber phone, OtpPurpose purpose, String code) {}

        final ConcurrentLinkedQueue<Sent> sent = new ConcurrentLinkedQueue<>();

        @Override
        public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
            sent.add(new Sent(phone, purpose, code));
        }

        String lastCodeFor(String phone) {
            PhoneNumber number = PhoneNumber.parse(phone);
            String last = null;
            for (Sent message : sent) {
                if (message.phone().equals(number)) {
                    last = message.code();
                }
            }
            return last;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Sender {
        @Bean
        @Primary
        CapturingSender capturingSender() {
            return new CapturingSender();
        }
    }

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> secrets = new ArrayList<>();

    @LocalServerPort private int port;
    @Autowired private CapturingSender sender;
    @Autowired private UserAccountRepository users;
    @Autowired private LoginSessionRepository sessions;
    @Autowired private AccessTokens accessTokens;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcClient jdbc;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private Clock clock;
    @Autowired private SignUpProperties properties;

    private UserAccount registered;

    @BeforeEach
    void clean() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        sender.sent.clear();
        secrets.clear();
        secrets.add(PASSWORD);
        registered =
                users.save(
                        new UserAccount(
                                "Asha Kumar", PhoneNumber.parse(REGISTERED_PHONE).e164(), now()));
    }

    // ------------------------------------------------------------------------------------------
    // The whole way
    // ------------------------------------------------------------------------------------------

    @Test
    void signsUpInThreeStepsAndLogsIn(CapturedOutput output) throws Exception {
        var started = send(START, startBody(NEW_PHONE, "rahul@example.com"));
        assertThat(started.statusCode()).isEqualTo(202);
        assertThat(header(started, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
        assertThat(header(started, "Cache-Control")).contains("no-store");
        JsonNode codeSent = json(started);
        assertThat(codeSent.propertyNames())
                .containsExactlyInAnyOrder("codeSentTo", "resendAfter", "validFor");
        assertThat(codeSent.get("codeSentTo").asString()).isEqualTo("+91********10");
        assertThat(codeSent.get("resendAfter").asLong()).isEqualTo(30);
        assertThat(codeSent.get("validFor").asLong()).isEqualTo(300);

        String code = sender.lastCodeFor(NEW_PHONE);
        assertThat(code).matches("[0-9]{6}");
        assertThat(sender.sent)
                .singleElement()
                .extracting(s -> s.purpose())
                .isEqualTo(OtpPurpose.SIGN_UP);
        secrets.add(code);

        var verified = send(VERIFY, body("phone", NEW_PHONE, "code", code));
        assertThat(verified.statusCode()).isEqualTo(200);
        JsonNode ticketBody = json(verified);
        assertThat(ticketBody.propertyNames()).containsExactlyInAnyOrder("ticket", "validFor");
        assertThat(ticketBody.get("validFor").asLong()).isEqualTo(900);
        String ticket = ticketBody.get("ticket").asString();
        assertThat(ticket).matches("[A-Za-z0-9_-]{43}");
        secrets.add(ticket);

        var completed = send(COMPLETE, completeBody(ticket, NEW_PHONE, "rahul@example.com"));
        assertThat(completed.statusCode()).as(completed.body()).isEqualTo(201);
        assertThat(header(completed, "Access-Control-Allow-Credentials")).isEqualTo("true");
        Matcher cookie = SET_COOKIE.matcher(header(completed, "Set-Cookie"));
        assertThat(cookie.matches()).as(header(completed, "Set-Cookie")).isTrue();
        String refreshToken = cookie.group(1);
        secrets.add(refreshToken);
        assertThat(Long.parseLong(cookie.group(2)))
                .isBetween(Duration.ofDays(30).toSeconds() - 5, Duration.ofDays(30).toSeconds());
        JsonNode tokens = json(completed);
        assertThat(tokens.propertyNames()).containsExactlyInAnyOrder("accessToken", "expiresIn");
        assertThat(tokens.get("expiresIn").asLong()).isEqualTo(900);
        String accessToken = tokens.get("accessToken").asString();
        secrets.add(accessToken);
        assertThat(completed.body()).doesNotContain(refreshToken, PASSWORD, ticket);

        // The account.
        UserAccount user = users.findByPhone("+919876543210").orElseThrow();
        assertThat(user.getFullName()).isEqualTo("Rahul Sharma");
        assertThat(user.getEmail()).isEqualTo("rahul@example.com");
        assertThat(user.getEmailVerifiedAt()).isNull();
        assertThat(user.getPhoneVerifiedAt()).isNotNull();
        assertThat(user.getPasswordHash()).startsWith("$argon2id$").doesNotContain(PASSWORD);
        assertThat(user.getPasswordChangedAt()).isNotNull();
        assertThat(user.getRole().name()).isEqualTo("STUDENT");
        assertThat(user.getStatus().name()).isEqualTo("ACTIVE");
        assertThat(user.getTermsAcceptedAt()).isNotNull();
        assertThat(user.wantsWhatsappUpdates()).isTrue();

        // The access token belongs to the new account and its session.
        Jwt jwt = accessTokens.decoder().decode(accessToken);
        assertThat(jwt.getSubject()).isEqualTo(user.getId().toString());
        assertThat(jwt.getClaimAsString("role")).isEqualTo("STUDENT");
        assertThat(sessions.findById(java.util.UUID.fromString(jwt.getClaimAsString("sid"))))
                .get()
                .satisfies(session -> assertThat(session.getUserId()).isEqualTo(user.getId()));

        // The refresh cookie works.
        var refreshed =
                client.send(
                        request(AuthController.REFRESH)
                                .POST(BodyPublishers.noBody())
                                .header("Origin", WEBSITE)
                                .header("Cookie", RefreshCookie.NAME + "=" + refreshToken)
                                .build(),
                        BodyHandlers.ofString());
        assertThat(refreshed.statusCode()).isEqualTo(200);
        Matcher rotated = SET_COOKIE.matcher(header(refreshed, "Set-Cookie"));
        assertThat(rotated.matches()).isTrue();
        secrets.add(rotated.group(1));
        secrets.add(json(refreshed).get("accessToken").asString());

        // The audit log, in order, and nothing secret in it.
        assertThat(auditTypes())
                .containsExactly("OTP_SENT", "SIGN_UP", "PHONE_VERIFIED", "LOGIN_SUCCEEDED");
        assertThat(
                        jdbc.sql(
                                        "select count(*) from audit_events where type in"
                                                + " ('SIGN_UP', 'PHONE_VERIFIED',"
                                                + " 'LOGIN_SUCCEEDED') and user_id = ? and"
                                                + " user_agent = ?")
                                .param(user.getId())
                                .param(USER_AGENT)
                                .query(Long.class)
                                .single())
                .isEqualTo(3);
        assertNothingSecretStored(output, "+919876543210");
    }

    @Test
    void theTicketWorksOnlyOnce() throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        assertThat(send(COMPLETE, completeBody(ticket, NEW_PHONE, null)).statusCode())
                .isEqualTo(201);

        var again = send(COMPLETE, completeBody(ticket, NEW_PHONE, null));
        assertReason(again, 400, "verification-expired");
        assertThat(users.count()).isEqualTo(2);
        assertThat(again.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void aTicketWorksOnlyForItsPhone() throws Exception {
        String ticket = ticketFor(NEW_PHONE);

        assertReason(
                send(COMPLETE, completeBody(ticket, "9000000010", null)),
                400,
                "verification-expired");
        assertThat(users.findByPhone("+919000000010")).isEmpty();
        // Refused before it is used: it proves only its own phone, so it stays for that one.
        assertThat(send(COMPLETE, completeBody(ticket, NEW_PHONE, null)).statusCode())
                .isEqualTo(201);
    }

    @Test
    void anExpiredOrMadeUpTicketIsRefused() throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        // What Redis does after 15 minutes.
        redis.delete(redis.keys(TestRedis.PREFIX + "ticket:*"));

        for (String bad : new String[] {ticket, "a".repeat(43), "", "not a ticket"}) {
            assertReason(
                    send(COMPLETE, completeBody(bad, NEW_PHONE, null)),
                    400,
                    "verification-expired");
        }
        var missing = completeBody(ticket, NEW_PHONE, null);
        missing.remove("ticket");
        assertReason(send(COMPLETE, missing), 400, "verification-expired");
        assertThat(users.count()).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------
    // No account is revealed
    // ------------------------------------------------------------------------------------------

    @Test
    void aRegisteredNumberGetsTheSameAnswerAndNoCode(CapturedOutput output) throws Exception {
        var forNew = send(START, startBody(NEW_PHONE, null));
        var forRegistered = send(START, startBody(REGISTERED_PHONE, null));

        assertThat(forRegistered.statusCode()).isEqualTo(forNew.statusCode()).isEqualTo(202);
        assertThat(forRegistered.body()).isEqualTo(forNew.body());
        assertThat(headersWithoutRequestId(forRegistered))
                .isEqualTo(headersWithoutRequestId(forNew));
        assertThat(sender.lastCodeFor(REGISTERED_PHONE)).isNull();
        assertThat(sender.sent).hasSize(1);
        assertThat(auditTypes()).containsExactly("OTP_SENT");

        // Asking again at once is refused alike, by the same cooldown.
        for (String path : new String[] {START, RESEND}) {
            Map<String, Object> newBody =
                    path.equals(START) ? startBody(NEW_PHONE, null) : body("phone", NEW_PHONE);
            Map<String, Object> registeredBody =
                    path.equals(START)
                            ? startBody(REGISTERED_PHONE, null)
                            : body("phone", REGISTERED_PHONE);
            var newAgain = send(path, newBody);
            var registeredAgain = send(path, registeredBody);
            assertReason(newAgain, 429, "too-many-attempts");
            assertReason(registeredAgain, 429, "too-many-attempts");
            assertThat(withoutRequestId(registeredAgain)).isEqualTo(withoutRequestId(newAgain));
            assertThat(Long.parseLong(header(registeredAgain, "Retry-After"))).isBetween(1L, 30L);
        }
        assertThat(sender.sent).hasSize(1);
        assertThat(output.toString()).doesNotContain("+919123456710", "9123456710");
    }

    @Test
    void everyAnswerOfStartAndResendTakesAtLeastTheMinimumTime() throws Exception {
        assertThat(properties.minimumAnswerTime()).isEqualTo(Duration.ofMillis(400));
        Map<String, Map<String, Object>> requests = new LinkedHashMap<>();
        requests.put("new number", startBody(NEW_PHONE, null));
        requests.put("registered number", startBody(REGISTERED_PHONE, null));
        requests.put("cooldown (429)", startBody(NEW_PHONE, null));
        requests.put("invalid (400)", body("fullName", "", "phone", "1"));
        for (var entry : requests.entrySet()) {
            long start = System.nanoTime();
            send(START, entry.getValue());
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .as(entry.getKey())
                    .isGreaterThanOrEqualTo(Duration.ofMillis(400));
        }
        long start = System.nanoTime();
        assertReason(send(RESEND, body("phone", REGISTERED_PHONE)), 429, "too-many-attempts");
        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isGreaterThanOrEqualTo(Duration.ofMillis(400));
    }

    @Test
    void aWrongCodeAndNoCodeGetTheSameAnswer() throws Exception {
        send(START, startBody(NEW_PHONE, null));
        send(START, startBody(REGISTERED_PHONE, null));
        String wrong = wrongCode(sender.lastCodeFor(NEW_PHONE));

        var wrongForNew = send(VERIFY, body("phone", NEW_PHONE, "code", wrong));
        var forRegistered = send(VERIFY, body("phone", REGISTERED_PHONE, "code", wrong));
        var neverAsked = send(VERIFY, body("phone", "9000000010", "code", wrong));
        var badlyFormed = send(VERIFY, body("phone", NEW_PHONE, "code", "12"));
        var noCode = send(VERIFY, body("phone", NEW_PHONE));

        for (var response : List.of(wrongForNew, forRegistered, neverAsked, badlyFormed, noCode)) {
            assertReason(response, 400, "code-not-accepted");
            assertThat(withoutRequestId(response)).isEqualTo(withoutRequestId(wrongForNew));
            assertThat(json(response).get("detail").asString())
                    .isEqualTo("That code didn't work. Check it or request a new one.");
            assertThat(response.body()).doesNotContain("attempt", wrong);
        }
    }

    @Test
    void fiveWrongCodesEndTheCode() throws Exception {
        send(START, startBody(NEW_PHONE, null));
        String code = sender.lastCodeFor(NEW_PHONE);
        for (int i = 0; i < 5; i++) {
            assertReason(
                    send(VERIFY, body("phone", NEW_PHONE, "code", wrongCode(code))),
                    400,
                    "code-not-accepted");
        }
        assertReason(
                send(VERIFY, body("phone", NEW_PHONE, "code", code)), 400, "code-not-accepted");
    }

    @Test
    void aNumberRegisteredInTheMeantimeCannotSignUp(CapturedOutput output) throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        users.save(new UserAccount("Someone Else", "+919876543210", now()));

        var response = send(COMPLETE, completeBody(ticket, NEW_PHONE, null));
        assertReason(response, 409, "phone-not-available");
        assertThat(json(response).get("detail").asString())
                .isEqualTo("This number can't be used to sign up. Try logging in.");
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(users.findByPhone("+919876543210").orElseThrow().getFullName())
                .isEqualTo("Someone Else");
        assertThat(auditTypes()).doesNotContain("SIGN_UP", "LOGIN_SUCCEEDED");
        assertThat(sessions.count()).isZero();
        // PostgreSQL's error is logged without the number.
        assertThat(output.toString()).doesNotContain("9876543210");
    }

    @Test
    void ofTwoSignUpsForOneNumberAtOnceOneWins() throws Exception {
        String first = ticketFor(NEW_PHONE);
        redis.delete(redis.keys(TestRedis.PREFIX + "otp:cooldown:*"));
        String second = ticketFor(NEW_PHONE);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> results = new ArrayList<>();
            for (String ticket : List.of(first, second)) {
                results.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return send(COMPLETE, completeBody(ticket, NEW_PHONE, null));
                                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<HttpResponse<String>> result : results) {
                statuses.add(result.get().statusCode());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(users.count()).isEqualTo(2);
        assertThat(sessions.count()).isEqualTo(1);
    }

    @Test
    void aTakenEmailIsRefusedWithoutUsingTheTicket() throws Exception {
        users.save(
                withEmail(
                        new UserAccount("Priya Das", "+919000000001", now()), "Rahul@Example.com"));
        String ticket = ticketFor(NEW_PHONE);

        var taken = send(COMPLETE, completeBody(ticket, NEW_PHONE, "rahul@example.com"));
        assertReason(taken, 409, "email-not-available");
        assertThat(taken.body()).doesNotContain("rahul@example.com", "Priya");

        // The same ticket still works with another address.
        var other = send(COMPLETE, completeBody(ticket, NEW_PHONE, "rahul.s@example.com"));
        assertThat(other.statusCode()).as(other.body()).isEqualTo(201);
    }

    // ------------------------------------------------------------------------------------------
    // Limits
    // ------------------------------------------------------------------------------------------

    @Test
    void limitsCodeRequestsPerPhone() throws Exception {
        // The first is sent, the next four are refused by the 30-second cooldown: all count.
        assertThat(send(START, startBody(NEW_PHONE, null)).statusCode()).isEqualTo(202);
        for (int i = 0; i < 4; i++) {
            var cooldown = send(RESEND, body("phone", NEW_PHONE));
            assertReason(cooldown, 429, "too-many-attempts");
            assertThat(Long.parseLong(header(cooldown, "Retry-After"))).isLessThanOrEqualTo(30);
        }
        var limited = send(RESEND, body("phone", NEW_PHONE));
        assertReason(limited, 429, "too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isGreaterThan(3500);
        assertThat(json(limited).get("retryAfter").asLong())
                .isEqualTo(Long.parseLong(header(limited, "Retry-After")));
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void limitsCodeRequestsPerAddress() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(
                            send(START, startBody("90000000" + String.format("%02d", i), null))
                                    .statusCode())
                    .isEqualTo(202);
        }
        var limited = send(START, startBody("9000000099", null));
        assertReason(limited, 429, "too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isGreaterThan(3500);
        assertThat(sender.sent).hasSize(10);
    }

    @Test
    void limitsCodeChecksPerAddress() throws Exception {
        for (int i = 0; i < 30; i++) {
            assertReason(
                    send(VERIFY, body("phone", "9000000010", "code", "000000")),
                    400,
                    "code-not-accepted");
        }
        var limited = send(VERIFY, body("phone", "9000000010", "code", "000000"));
        assertReason(limited, 429, "too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isPositive();
    }

    @Test
    void limitsAttemptsToFinishPerAddress() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertReason(
                    send(COMPLETE, completeBody("a".repeat(43), NEW_PHONE, null)),
                    400,
                    "verification-expired");
        }
        var limited = send(COMPLETE, completeBody("a".repeat(43), NEW_PHONE, null));
        assertReason(limited, 429, "too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isGreaterThan(3500);
    }

    @Test
    void theWebsiteCanReadRetryAfter() throws Exception {
        var preflight =
                client.send(
                        request(START)
                                .method("OPTIONS", BodyPublishers.noBody())
                                .header("Origin", WEBSITE)
                                .header("Access-Control-Request-Method", "POST")
                                .header("Access-Control-Request-Headers", "content-type")
                                .build(),
                        BodyHandlers.ofString());
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(header(preflight, "Access-Control-Allow-Credentials")).isEqualTo("true");

        send(START, startBody(NEW_PHONE, null));
        var limited = send(START, startBody(NEW_PHONE, null));
        assertThat(header(limited, "Access-Control-Expose-Headers")).contains("Retry-After");
    }

    // ------------------------------------------------------------------------------------------
    // Other websites, validation
    // ------------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"", "https://evil.example", "http://www.example.com", "null"})
    void otherWebsitesAreRefused(String origin) throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        sender.sent.clear();
        redis.delete(redis.keys(TestRedis.PREFIX + "otp:cooldown:*"));

        Map<String, Map<String, Object>> requests = new LinkedHashMap<>();
        requests.put(START, startBody("9000000010", null));
        requests.put(RESEND, body("phone", "9000000010"));
        requests.put(VERIFY, body("phone", NEW_PHONE, "code", "000000"));
        requests.put(COMPLETE, completeBody(ticket, NEW_PHONE, null));
        for (var entry : requests.entrySet()) {
            HttpRequest.Builder request = jsonPost(entry.getKey(), entry.getValue());
            if (!origin.isEmpty()) {
                request.header("Origin", origin);
            }
            var response = client.send(request.build(), BodyHandlers.ofString());
            assertThat(response.statusCode()).as(entry.getKey()).isEqualTo(403);
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        }
        assertThat(sender.sent).isEmpty();
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void anOldAccessTokenDoesNotStopSignUp() throws Exception {
        var response =
                client.send(
                        jsonPost(START, startBody(NEW_PHONE, null))
                                .header("Origin", WEBSITE)
                                .header("Authorization", "Bearer expired.or.invalid")
                                .build(),
                        BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(202);
    }

    @Test
    void theDetailsOfStepOneAreChecked() throws Exception {
        var response =
                send(
                        START,
                        body("fullName", "   ", "phone", "98765 4321", "email", "not-an-address"));
        assertReason(response, 400, "invalid");
        assertThat(fieldsWithProblems(response))
                .containsExactlyInAnyOrder("fullName", "phone", "email");
        assertThat(response.body()).doesNotContain("98765 4321", "not-an-address");
        assertThat(sender.sent).isEmpty();

        assertThat(
                        fieldsWithProblems(
                                send(START, body("fullName", "x".repeat(101), "phone", NEW_PHONE))))
                .containsExactly("fullName");
        assertThat(fieldsWithProblems(send(START, body("fullName", "12345", "phone", NEW_PHONE))))
                .containsExactly("fullName");
        assertThat(fieldsWithProblems(send(START, body("fullName", "Ra\nhul", "phone", NEW_PHONE))))
                .containsExactly("fullName");
        assertThat(fieldsWithProblems(send(START, body("fullName", "Rahul"))))
                .containsExactly("phone");
        assertThat(fieldsWithProblems(send(RESEND, body("phone", "+1 555 0100"))))
                .containsExactly("phone");
        assertThat(fieldsWithProblems(send(VERIFY, body("code", "123456"))))
                .containsExactly("phone");
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void thePasswordIsCheckedButNeverRepeated(CapturedOutput output) throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        for (String bad :
                new String[] {"short1!", "NoNumberHere!", "NoSymbolHere1", "9876543210!"}) {
            secrets.add(bad);
            var body = completeBody(ticket, NEW_PHONE, null);
            body.put("password", bad);
            var response = send(COMPLETE, body);
            assertReason(response, 400, "invalid");
            assertThat(fieldsWithProblems(response)).containsOnly("password");
            assertThat(response.body()).doesNotContain(bad);
        }
        var noTerms = completeBody(ticket, NEW_PHONE, null);
        noTerms.put("acceptedTerms", false);
        noTerms.put("fullName", "");
        noTerms.put("email", "bad");
        noTerms.remove("password");
        assertThat(fieldsWithProblems(send(COMPLETE, noTerms)))
                .containsExactlyInAnyOrder("acceptedTerms", "fullName", "email", "password");

        // None of these used the ticket up.
        assertThat(send(COMPLETE, completeBody(ticket, NEW_PHONE, null)).statusCode())
                .isEqualTo(201);
        for (String secret : secrets) {
            assertThat(output.toString()).doesNotContain(secret);
        }
    }

    @Test
    void whatsappUpdatesAreOffUnlessTicked() throws Exception {
        String ticket = ticketFor(NEW_PHONE);
        var body = completeBody(ticket, NEW_PHONE, null);
        body.remove("whatsappUpdates");
        assertThat(send(COMPLETE, body).statusCode()).isEqualTo(201);
        UserAccount user = users.findByPhone("+919876543210").orElseThrow();
        assertThat(user.wantsWhatsappUpdates()).isFalse();
        assertThat(user.getEmail()).isNull();
    }

    @Test
    void aBodyThatIsNotJsonIsRefused() throws Exception {
        var response =
                client.send(
                        request(START)
                                .POST(BodyPublishers.ofString("fullName=Rahul&phone=" + NEW_PHONE))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .header("Origin", WEBSITE)
                                .build(),
                        BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(415);
        var broken =
                client.send(
                        request(COMPLETE)
                                .POST(BodyPublishers.ofString("{\"password\":\"" + PASSWORD))
                                .header("Content-Type", "application/json")
                                .header("Origin", WEBSITE)
                                .build(),
                        BodyHandlers.ofString());
        assertThat(broken.statusCode()).isEqualTo(400);
        assertThat(broken.body()).doesNotContain(PASSWORD);
    }

    // ------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------

    private static final String START = SignUpController.START;
    private static final String RESEND = SignUpController.RESEND;
    private static final String VERIFY = SignUpController.VERIFY;
    private static final String COMPLETE = SignUpController.COMPLETE;

    private String ticketFor(String phone) throws Exception {
        var started = send(START, startBody(phone, null));
        assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
        String code = sender.lastCodeFor(phone);
        secrets.add(code);
        var verified = send(VERIFY, body("phone", phone, "code", code));
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        String ticket = json(verified).get("ticket").asString();
        secrets.add(ticket);
        return ticket;
    }

    private static Map<String, Object> startBody(String phone, String email) {
        Map<String, Object> body = body("fullName", "Rahul Sharma", "phone", phone);
        if (email != null) {
            body.put("email", email);
        }
        return body;
    }

    private static Map<String, Object> completeBody(String ticket, String phone, String email) {
        Map<String, Object> body =
                body(
                        "ticket",
                        ticket,
                        "phone",
                        phone,
                        "fullName",
                        "  Rahul Sharma ",
                        "password",
                        PASSWORD,
                        "acceptedTerms",
                        true,
                        "whatsappUpdates",
                        true);
        if (email != null) {
            body.put("email", email);
        }
        return body;
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("User-Agent", USER_AGENT);
    }

    private HttpRequest.Builder jsonPost(String path, Map<String, Object> body) {
        return request(path)
                .POST(BodyPublishers.ofString(jsonMapper.writeValueAsString(body)))
                .header("Content-Type", "application/json");
    }

    private HttpResponse<String> send(String path, Map<String, Object> body)
            throws IOException, InterruptedException {
        return client.send(
                jsonPost(path, body).header("Origin", WEBSITE).build(), BodyHandlers.ofString());
    }

    private JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }

    private static String header(HttpResponse<?> response, String name) {
        assertThat(response.headers().allValues(name)).as(name).hasSize(1);
        return response.headers().allValues(name).getFirst();
    }

    private void assertReason(HttpResponse<String> response, int status, String reason) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        JsonNode problem = json(response);
        assertThat(problem.get("status").asInt()).isEqualTo(status);
        assertThat(problem.get("reason").asString()).isEqualTo(reason);
        assertThat(problem.get("requestId").asString()).isEqualTo(header(response, "X-Request-Id"));
        if (status == 429) {
            assertThat(problem.get("retryAfter").asLong())
                    .isEqualTo(Long.parseLong(header(response, "Retry-After")));
        }
        for (String secret : secrets) {
            assertThat(response.body()).doesNotContain(secret);
        }
    }

    private List<String> fieldsWithProblems(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        List<String> fields = new ArrayList<>();
        for (JsonNode error : json(response).get("errors")) {
            fields.add(error.get("field").asString());
            assertThat(error.get("message").asString()).isNotBlank();
        }
        return fields;
    }

    /** The body without the ID of the request, which is new every time. */
    private String withoutRequestId(HttpResponse<String> response) {
        ObjectNode problem = (ObjectNode) json(response);
        problem.remove("requestId");
        problem.remove("instance");
        return problem.toString();
    }

    private static Map<String, List<String>> headersWithoutRequestId(HttpResponse<?> response) {
        Map<String, List<String>> headers = new LinkedHashMap<>(response.headers().map());
        headers.remove("x-request-id");
        headers.remove("date");
        return headers;
    }

    private List<String> auditTypes() {
        return jdbc.sql("select type from audit_events order by id").query(String.class).list();
    }

    /** Neither the log, Redis nor the audit log holds a secret or the phone number. */
    private void assertNothingSecretStored(CapturedOutput output, String phone) {
        List<String> stored = new ArrayList<>();
        for (String key : redis.keys(TestRedis.PREFIX + "*")) {
            stored.add(key);
            DataType type = redis.type(key);
            switch (type) {
                case STRING -> stored.add(redis.opsForValue().get(key));
                case HASH ->
                        redis.opsForHash()
                                .entries(key)
                                .forEach((field, value) -> stored.add(field + "=" + value));
                case ZSET -> stored.addAll(redis.opsForZSet().range(key, 0, -1));
                default -> stored.add(type.code());
            }
        }
        stored.addAll(
                jdbc.sql("select detail::text || ' ' || coalesce(user_agent, '') from audit_events")
                        .query(String.class)
                        .list());
        String national = phone.substring(3);
        for (String text : stored) {
            assertThat(text).doesNotContain(national);
            for (String secret : secrets) {
                assertThat(text).doesNotContain(secret);
            }
        }
        for (String secret : secrets) {
            assertThat(output.toString()).doesNotContain(secret);
        }
        assertThat(output.toString()).doesNotContain(national);
    }

    private static String wrongCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private static UserAccount withEmail(UserAccount user, String email) {
        user.changeEmail(email, user.getCreatedAt());
        return user;
    }

    private Instant now() {
        return clock.instant();
    }
}
