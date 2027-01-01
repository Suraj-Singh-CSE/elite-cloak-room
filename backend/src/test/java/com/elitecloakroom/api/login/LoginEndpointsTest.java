package com.elitecloakroom.api.login;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.auth.LoginSessionRepository;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpSender;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.user.MeController;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The login addresses over real HTTP, with PostgreSQL, Redis and the settings of production. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com")
@Import({TestClockConfiguration.class, LoginEndpointsTest.Sender.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class LoginEndpointsTest {

    private static final String WEBSITE = "https://www.example.com";
    private static final String PHONE = "+919876543210";
    private static final String EMAIL = "Asha.Kumar@Example.in";
    private static final String PASSWORD = "Correct#Horse1";
    private static final String WRONG = "Wrong#Horse1";
    private static final String UNKNOWN_PHONE = "9123456789";

    private static final Pattern SET_COOKIE =
            Pattern.compile(
                    "__Secure-ecr_refresh=([A-Za-z0-9_-]{43}); Path=/api/v1/auth;"
                            + " Max-Age=(\\d+); Expires=[^;]+ GMT; Secure; HttpOnly;"
                            + " SameSite=Strict");

    private static final String CLEAR_COOKIE =
            "__Secure-ecr_refresh=; Path=/api/v1/auth; Max-Age=0;"
                    + " Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure; HttpOnly; SameSite=Strict";

    /** Keeps the codes instead of sending them. */
    static class CapturingSender implements OtpSender {

        record Sent(String phone, OtpPurpose purpose, String code) {}

        final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
            sent.add(new Sent(phone.e164(), purpose, code));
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
    private final List<String> secrets = Collections.synchronizedList(new ArrayList<>());

    @LocalServerPort private int port;
    @Autowired private UserAccountRepository users;
    @Autowired private LoginSessionRepository sessionRows;
    @Autowired private PasswordHasher hasher;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private CapturingSender sender;

    private UserAccount user;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        sender.sent.clear();
        secrets.clear();
        secrets.add(PASSWORD);
        secrets.add(WRONG);
        user = createUser(PHONE, EMAIL, hasher.hash(PASSWORD));
    }

    // ---------------------------------------------------------------------------------------
    // Password login
    // ---------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(
            strings = {
                "+919876543210",
                "98765 43210",
                "09876543210",
                "asha.kumar@example.in",
                "ASHA.KUMAR@EXAMPLE.IN",
                "  Asha.Kumar@Example.in "
            })
    void logsInWithPhoneOrEmailAndPassword(String identifier, CapturedOutput output)
            throws Exception {
        var response = send(passwordLogin(identifier, PASSWORD));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(header(response, "Cache-Control")).contains("no-store");
        assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
        assertThat(header(response, "Access-Control-Allow-Credentials")).isEqualTo("true");
        String refreshToken = cookie(response);
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.propertyNames()).containsExactlyInAnyOrder("accessToken", "expiresIn");
        assertThat(body.get("expiresIn").asLong()).isEqualTo(900);
        String accessToken = body.get("accessToken").asString();
        secrets.add(accessToken);
        assertThat(response.body()).doesNotContain(refreshToken);

        // The access token works, and the cookie refreshes.
        var me = send(request(MeController.PATH).header("Authorization", "Bearer " + accessToken));
        assertThat(me.statusCode()).isEqualTo(200);
        var refreshed =
                send(
                        withCookie(post(AuthController.REFRESH), refreshToken)
                                .header("Origin", WEBSITE));
        assertThat(refreshed.statusCode()).isEqualTo(200);
        secrets.add(cookie(refreshed));

        assertThat(auditDetails("LOGIN_SUCCEEDED"))
                .singleElement()
                .satisfies(
                        detail ->
                                assertThat(detail.get("method").asString()).isEqualTo("PASSWORD"));
        assertNoSecretIn(output);
    }

    @Test
    void everyFailureLooksTheSame(CapturedOutput output) throws Exception {
        createUser("+919000000001", "nopassword@example.in", null);
        UserAccount disabled = createUser("+919000000002", "off@example.in", hasher.hash(PASSWORD));
        disabled.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(disabled);
        UserAccount locked =
                createUser("+919000000003", "locked@example.in", hasher.hash(PASSWORD));
        locked.changeStatus(UserStatus.LOCKED, clock.instant());
        users.save(locked);

        List<HttpResponse<String>> answers =
                List.of(
                        send(passwordLogin(PHONE, WRONG)),
                        send(passwordLogin(EMAIL, WRONG)),
                        send(passwordLogin(UNKNOWN_PHONE, WRONG)),
                        send(passwordLogin("nobody@example.in", PASSWORD)),
                        send(passwordLogin("+919000000001", PASSWORD)),
                        send(passwordLogin("nopassword@example.in", "")),
                        send(passwordLogin("+919000000002", PASSWORD)),
                        send(passwordLogin("+919000000003", PASSWORD)),
                        send(passwordLogin(PHONE, "x".repeat(1024))));
        JsonNode first = withoutRequestId(answers.getFirst());
        assertThat(first.get("status").asInt()).isEqualTo(401);
        assertThat(first.get("reason").asString()).isEqualTo("wrong-credentials");
        assertThat(first.get("detail").asString())
                .isEqualTo("The phone/email or password is wrong.");
        for (HttpResponse<String> answer : answers) {
            if (answer == answers.get(5)) {
                // An empty password is refused by validation, before anything is looked up.
                assertProblem(answer, 400);
                continue;
            }
            assertProblem(answer, 401);
            assertThat(withoutRequestId(answer)).isEqualTo(first);
            assertThat(answer.headers().firstValue("Set-Cookie")).isEmpty();
            assertThat(answer.headers().firstValue("Retry-After")).isEmpty();
            assertThat(answer.headers().firstValue("WWW-Authenticate")).isEmpty();
        }
        assertThat(sessionRows.count()).isZero();
        assertNoSecretIn(output);
        assertThat(output.toString()).contains("Password login refused: UNKNOWN_ACCOUNT");
    }

    @Test
    void fiveWrongPasswordsPausePasswordLogin(CapturedOutput output) throws Exception {
        for (int i = 1; i <= 4; i++) {
            assertProblem(send(passwordLogin(PHONE, WRONG)), 401);
            assertThat(failedCount()).isEqualTo(i);
        }
        var fifth = send(passwordLogin(EMAIL, WRONG));
        assertLocked(fifth, 900);
        assertThat(failedCount()).isEqualTo(5);
        assertThat(lockedUntil())
                .isEqualTo(TestClockConfiguration.START.plus(Duration.ofMinutes(15)));
        assertThat(auditDetails("ACCOUNT_LOCKED"))
                .singleElement()
                .satisfies(
                        detail -> {
                            assertThat(detail.get("failedLogins").asInt()).isEqualTo(5);
                            assertThat(detail.get("lockSeconds").asLong()).isEqualTo(900);
                        });

        // While paused, even the right password is refused without being checked or counted.
        clock.advance(Duration.ofMinutes(10));
        var paused = send(passwordLogin(PHONE, PASSWORD));
        assertLocked(paused, 300);
        assertThat(withoutRequestId(paused))
                .isEqualTo(withoutRequestId(fifth).put("retryAfter", 300));
        assertThat(failedCount()).isEqualTo(5);
        assertThat(sessionRows.count()).isZero();

        // After the cool-down the right password works and sets everything back.
        clock.advance(Duration.ofMinutes(5));
        var after = send(passwordLogin(PHONE, PASSWORD));
        assertThat(after.statusCode()).isEqualTo(200);
        secrets.add(cookie(after));
        assertThat(failedCount()).isZero();
        assertThat(lockedUntil()).isNull();
        assertNoSecretIn(output);
    }

    @Test
    void afterTheCoolDownAWrongPasswordCountsAsTheFirst() throws Exception {
        for (int i = 0; i < 5; i++) {
            send(passwordLogin(PHONE, WRONG));
        }
        clock.advance(Duration.ofMinutes(15));
        assertProblem(send(passwordLogin(PHONE, WRONG)), 401);
        assertThat(failedCount()).isEqualTo(1);
        assertThat(lockedUntil()).isNull();
    }

    @Test
    void aRightPasswordSetsTheCountBack() throws Exception {
        send(passwordLogin(PHONE, WRONG));
        send(passwordLogin(PHONE, WRONG));
        assertThat(failedCount()).isEqualTo(2);
        var ok = send(passwordLogin(PHONE, PASSWORD));
        assertThat(ok.statusCode()).isEqualTo(200);
        secrets.add(cookie(ok));
        assertThat(failedCount()).isZero();
    }

    @Test
    void aPhoneOrEmailWithoutAnAccountPausesTheSameWay() throws Exception {
        List<JsonNode> real = new ArrayList<>();
        List<JsonNode> unknown = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            var realAnswer = send(passwordLogin(PHONE, WRONG));
            var unknownAnswer = send(passwordLogin(UNKNOWN_PHONE, WRONG));
            assertThat(unknownAnswer.statusCode()).isEqualTo(realAnswer.statusCode());
            assertThat(unknownAnswer.headers().firstValue("Retry-After"))
                    .isEqualTo(realAnswer.headers().firstValue("Retry-After"));
            real.add(withoutRequestId(realAnswer));
            unknown.add(withoutRequestId(unknownAnswer));
        }
        assertThat(unknown).isEqualTo(real);
        assertThat(real.get(4).get("reason").asString()).isEqualTo("password-login-paused");

        // Email addresses too, whatever their case.
        for (int i = 0; i < 4; i++) {
            assertProblem(send(passwordLogin("Nobody@Example.in", WRONG)), 401);
        }
        assertLocked(send(passwordLogin("nobody@example.IN", WRONG)), 900);
        // The keys hold no phone number or email.
        assertThat(redis.keys(TestRedis.PREFIX + "*").toString())
                .doesNotContain("9123456789", "nobody", "example");
    }

    @Test
    void otpLoginStillWorksWhilePasswordLoginIsPaused(CapturedOutput output) throws Exception {
        for (int i = 0; i < 5; i++) {
            send(passwordLogin(PHONE, WRONG));
        }
        assertThat(lockedUntil()).isNotNull();

        assertThat(send(otpRequest(PHONE)).statusCode()).isEqualTo(202);
        String code = lastCode();
        var login = send(otpVerify(PHONE, code));
        assertThat(login.statusCode()).isEqualTo(200);
        secrets.add(cookie(login));
        secrets.add(jsonMapper.readTree(login.body()).get("accessToken").asString());
        assertThat(failedCount()).isZero();
        assertThat(lockedUntil()).isNull();

        var password = send(passwordLogin(PHONE, PASSWORD));
        assertThat(password.statusCode()).isEqualTo(200);
        secrets.add(cookie(password));
        assertNoSecretIn(output);
    }

    @Test
    void wrongPasswordsAtTheSameMomentAreCountedExactly() throws Exception {
        List<HttpResponse<String>> answers = parallel(3, () -> send(passwordLogin(PHONE, WRONG)));
        assertThat(answers).allSatisfy(answer -> assertThat(answer.statusCode()).isEqualTo(401));
        assertThat(failedCount()).isEqualTo(3);

        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        user = createUser(PHONE, EMAIL, hasher.hash(PASSWORD));

        answers = parallel(8, () -> send(passwordLogin(PHONE, WRONG)));
        assertThat(failedCount()).isEqualTo(5);
        assertThat(lockedUntil()).isNotNull();
        assertThat(auditDetails("ACCOUNT_LOCKED")).hasSize(1);
        long counted =
                auditDetails("LOGIN_FAILED").stream()
                        .filter(detail -> detail.get("reason").asString().equals("WRONG_PASSWORD"))
                        .count();
        assertThat(counted).isEqualTo(5);
        assertThat(answers.stream().filter(answer -> answer.statusCode() == 401)).hasSize(4);
        assertThat(answers.stream().filter(answer -> answer.statusCode() == 429)).hasSize(4);
    }

    @Test
    void aWeakerHashIsReplacedAtLogin() throws Exception {
        String weak = new Argon2PasswordEncoder(16, 32, 1, 4096, 1).encode(PASSWORD);
        jdbc.sql("update users set password_hash = :hash where id = :id")
                .param("hash", weak)
                .param("id", user.getId())
                .update();
        Instant changedAt = users.findById(user.getId()).orElseThrow().getPasswordChangedAt();

        var response = send(passwordLogin(PHONE, PASSWORD));
        assertThat(response.statusCode()).isEqualTo(200);
        secrets.add(cookie(response));

        UserAccount after = users.findById(user.getId()).orElseThrow();
        assertThat(after.getPasswordHash()).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(hasher.needsRehash(after.getPasswordHash())).isFalse();
        assertThat(hasher.matches(PASSWORD, after.getPasswordHash())).isTrue();
        assertThat(after.getPasswordChangedAt()).isEqualTo(changedAt);
    }

    @Test
    void passwordLoginIsRateLimited() throws Exception {
        // Per phone or email: 10 in 15 minutes, right or wrong, with or without an account.
        for (int i = 0; i < 10; i++) {
            assertThat(send(passwordLogin("someone@example.in", WRONG)).statusCode())
                    .isIn(401, 429);
        }
        var limited = send(passwordLogin("someone@example.in", WRONG));
        assertProblem(limited, 429);
        assertThat(jsonMapper.readTree(limited.body()).get("reason").asString())
                .isEqualTo("too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isBetween(1L, 900L);

        // Per client address: 20 in 15 minutes. The refused one above was not counted.
        for (int i = 0; i < 10; i++) {
            send(passwordLogin("other" + i + "@example.in", WRONG));
        }
        var perIp = send(passwordLogin(PHONE, PASSWORD));
        assertProblem(perIp, 429);
        assertThat(jsonMapper.readTree(perIp.body()).get("reason").asString())
                .isEqualTo("too-many-attempts");
        assertThat(failedCount()).isZero();
    }

    @Test
    void theRequestMustBeValid() throws Exception {
        assertProblem(send(json(post(LoginController.PASSWORD), "{}")), 400);
        assertProblem(send(json(post(LoginController.PASSWORD), "not json")), 400);
        assertProblem(
                send(
                        post(LoginController.PASSWORD)
                                .header("Origin", WEBSITE)
                                .header("Content-Type", "application/x-www-form-urlencoded")),
                415);
    }

    // ---------------------------------------------------------------------------------------
    // OTP login
    // ---------------------------------------------------------------------------------------

    @Test
    void aCodeIsSentOnlyToAnAccountButTheAnswerIsTheSame() throws Exception {
        UserAccount disabled = createUser("+919000000002", null, null);
        disabled.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(disabled);

        var known = send(otpRequest("98765 43210"));
        var unknown = send(otpRequest(UNKNOWN_PHONE));
        var off = send(otpRequest("+919000000002"));

        for (var answer : List.of(known, unknown, off)) {
            assertThat(answer.statusCode()).isEqualTo(202);
            JsonNode body = jsonMapper.readTree(answer.body());
            assertThat(body.propertyNames())
                    .containsExactlyInAnyOrder("codeSentTo", "resendAfter", "validFor");
            assertThat(body.get("resendAfter").asLong()).isEqualTo(30);
            assertThat(body.get("validFor").asLong()).isEqualTo(300);
        }
        assertThat(jsonMapper.readTree(known.body()).get("codeSentTo").asString())
                .isEqualTo("+91********10");
        assertThat(jsonMapper.readTree(unknown.body()).get("codeSentTo").asString())
                .isEqualTo("+91********89");
        assertThat(sender.sent)
                .singleElement()
                .satisfies(
                        sent -> {
                            assertThat(sent.phone()).isEqualTo(PHONE);
                            assertThat(sent.purpose()).isEqualTo(OtpPurpose.LOGIN);
                        });

        // The cooldown is the same for both, too.
        var knownAgain = send(otpRequest(PHONE));
        var unknownAgain = send(otpRequest(UNKNOWN_PHONE));
        assertProblem(knownAgain, 429);
        assertProblem(unknownAgain, 429);
        assertThat(withoutRequestId(unknownAgain)).isEqualTo(withoutRequestId(knownAgain));
        assertThat(header(unknownAgain, "Retry-After"))
                .isEqualTo(header(knownAgain, "Retry-After"));
        assertThat(jsonMapper.readTree(knownAgain.body()).get("reason").asString())
                .isEqualTo("resend-cooldown");
        assertThat(sender.sent).hasSize(1);

        // And the limit per phone: 5 an hour.
        for (int i = 0; i < 4; i++) {
            clock.advance(Duration.ofSeconds(31));
            redis.delete(redis.keys(TestRedis.PREFIX + "otp:cooldown:*"));
            assertThat(send(otpRequest(PHONE)).statusCode()).isEqualTo(202);
            assertThat(send(otpRequest(UNKNOWN_PHONE)).statusCode()).isEqualTo(202);
        }
        redis.delete(redis.keys(TestRedis.PREFIX + "otp:cooldown:*"));
        var knownLimited = send(otpRequest(PHONE));
        var unknownLimited = send(otpRequest(UNKNOWN_PHONE));
        assertProblem(knownLimited, 429);
        assertProblem(unknownLimited, 429);
        assertThat(withoutRequestId(unknownLimited)).isEqualTo(withoutRequestId(knownLimited));
        assertThat(jsonMapper.readTree(knownLimited.body()).get("reason").asString())
                .isEqualTo("too-many-attempts");
        assertThat(sender.sent)
                .hasSize(5)
                .allSatisfy(sent -> assertThat(sent.phone()).isEqualTo(PHONE));
    }

    @Test
    void everyAnswerOfTheCodeRequestTakesTheSameLeastTime() throws Exception {
        for (HttpRequest.Builder request :
                List.of(
                        otpRequest(PHONE),
                        otpRequest(UNKNOWN_PHONE),
                        otpRequest(PHONE),
                        otpRequest("12345"))) {
            long start = System.nanoTime();
            var answer = send(request);
            Duration took = Duration.ofNanos(System.nanoTime() - start);
            assertThat(answer.statusCode()).isIn(202, 429, 400);
            assertThat(took)
                    .as("answer %s", answer.statusCode())
                    .isGreaterThanOrEqualTo(Duration.ofMillis(400));
        }
        secrets.add(lastCode());
    }

    @Test
    void theRightCodeLogsIn(CapturedOutput output) throws Exception {
        assertThat(send(otpRequest(PHONE)).statusCode()).isEqualTo(202);
        String code = lastCode();

        var response = send(otpVerify("98765-43210", code));
        assertThat(response.statusCode()).isEqualTo(200);
        String refreshToken = cookie(response);
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.propertyNames()).containsExactlyInAnyOrder("accessToken", "expiresIn");
        secrets.add(body.get("accessToken").asString());
        assertThat(response.body()).doesNotContain(refreshToken);
        assertThat(auditDetails("LOGIN_SUCCEEDED"))
                .singleElement()
                .satisfies(detail -> assertThat(detail.get("method").asString()).isEqualTo("OTP"));

        // The code works once.
        assertProblem(send(otpVerify(PHONE, code)), 401);
        assertNoSecretIn(output);
    }

    @Test
    void everyWrongCodeLooksTheSame(CapturedOutput output) throws Exception {
        send(otpRequest(PHONE));
        String code = lastCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        UserAccount disabled = createUser("+919000000002", null, null);

        List<HttpResponse<String>> answers =
                new ArrayList<>(
                        List.of(
                                send(otpVerify(PHONE, wrong)),
                                send(otpVerify(PHONE, "12ab")),
                                send(otpVerify(UNKNOWN_PHONE, code)),
                                send(otpVerify("+919000000002", code))));
        // A code for a phone whose account was disabled after it was sent.
        send(otpRequest("+919000000002"));
        String disabledCode = lastCode();
        disabled = users.findById(disabled.getId()).orElseThrow();
        disabled.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(disabled);
        answers.add(send(otpVerify("+919000000002", disabledCode)));

        JsonNode first = withoutRequestId(answers.getFirst());
        assertThat(first.get("reason").asString()).isEqualTo("code-not-accepted");
        assertThat(first.get("detail").asString()).isEqualTo("The code is wrong or has expired.");
        for (var answer : answers) {
            assertProblem(answer, 401);
            assertThat(withoutRequestId(answer)).isEqualTo(first);
            assertThat(answer.headers().firstValue("Set-Cookie")).isEmpty();
        }
        assertThat(sessionRows.count()).isZero();
        secrets.add(code);
        secrets.add(disabledCode);
        assertNoSecretIn(output);
    }

    @Test
    void codeChecksAreRateLimited() throws Exception {
        for (int i = 0; i < 30; i++) {
            send(otpVerify(UNKNOWN_PHONE, "123456"));
        }
        var limited = send(otpVerify(PHONE, "123456"));
        assertProblem(limited, 429);
        assertThat(jsonMapper.readTree(limited.body()).get("reason").asString())
                .isEqualTo("too-many-attempts");
        assertThat(Long.parseLong(header(limited, "Retry-After"))).isPositive();
    }

    @Test
    void aBadPhoneNumberIsRefusedWithoutRepeatingIt(CapturedOutput output) throws Exception {
        var response = send(otpRequest("12345"));
        assertProblem(response, 400);
        assertThat(jsonMapper.readTree(response.body()).get("reason").asString())
                .isEqualTo("invalid-phone");
        assertThat(response.body()).doesNotContain("12345");
        assertProblem(send(otpVerify("12345", "123456")), 400);
        assertThat(output.toString()).doesNotContain("12345\"");
    }

    // ---------------------------------------------------------------------------------------
    // Log out everywhere, who am I
    // ---------------------------------------------------------------------------------------

    @Test
    void logoutAllEndsEverySession(CapturedOutput output) throws Exception {
        var first = send(passwordLogin(PHONE, PASSWORD));
        var second = send(passwordLogin(EMAIL, PASSWORD));
        String firstCookie = cookie(first);
        String secondCookie = cookie(second);
        String accessToken = jsonMapper.readTree(second.body()).get("accessToken").asString();
        secrets.add(accessToken);

        assertProblem(send(post(LoginController.LOGOUT_ALL).header("Origin", WEBSITE)), 401);
        assertProblem(
                send(
                        post(LoginController.LOGOUT_ALL)
                                .header("Authorization", "Bearer " + accessToken)),
                403);

        var response =
                send(
                        post(LoginController.LOGOUT_ALL)
                                .header("Origin", WEBSITE)
                                .header("Authorization", "Bearer " + accessToken));
        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(header(response, "Set-Cookie")).isEqualTo(CLEAR_COOKIE);
        assertThat(sessionRows.findAll())
                .hasSize(2)
                .allSatisfy(
                        session ->
                                assertThat(session.getRevokeReason())
                                        .isEqualTo(RevokeReason.LOGOUT));

        for (String cookie : List.of(firstCookie, secondCookie)) {
            assertProblem(
                    send(
                            withCookie(post(AuthController.REFRESH), cookie)
                                    .header("Origin", WEBSITE)),
                    401);
        }
        assertNoSecretIn(output);
    }

    @Test
    void meShowsTheAccountWithoutSecrets() throws Exception {
        var login = send(passwordLogin(PHONE, PASSWORD));
        secrets.add(cookie(login));
        String accessToken = jsonMapper.readTree(login.body()).get("accessToken").asString();
        secrets.add(accessToken);

        var me = send(request(MeController.PATH).header("Authorization", "Bearer " + accessToken));
        assertThat(me.statusCode()).isEqualTo(200);
        JsonNode body = jsonMapper.readTree(me.body());
        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "fullName",
                        "phoneMasked",
                        "email",
                        "role",
                        "hasPassword",
                        "createdAt");
        assertThat(body.get("id").asString()).isEqualTo(user.getId().toString());
        assertThat(body.get("fullName").asString()).isEqualTo("Asha Kumar");
        assertThat(body.get("phoneMasked").asString()).isEqualTo("+91********10");
        assertThat(body.get("email").asString()).isEqualTo(EMAIL);
        assertThat(body.get("role").asString()).isEqualTo("STUDENT");
        assertThat(body.get("hasPassword").asBoolean()).isTrue();
        assertThat(Instant.parse(body.get("createdAt").asString()))
                .isEqualTo(TestClockConfiguration.START);
        assertThat(me.body()).doesNotContain(PHONE, "argon2", "failed", "locked", "version");

        var missing = send(request(MeController.PATH));
        assertProblem(missing, 401);
        assertThat(header(missing, "WWW-Authenticate")).isEqualTo("Bearer");

        // An account without email or password, and one that was disabled.
        UserAccount other = createUser("+919000000001", null, null);
        jdbc.sql("update users set status = 'DISABLED' where id = :id")
                .param("id", user.getId())
                .update();
        assertProblem(
                send(request(MeController.PATH).header("Authorization", "Bearer " + accessToken)),
                401);
        assertThat(other.hasPassword()).isFalse();
    }

    @Test
    void meOfAnAccountWithoutEmailOrPassword() throws Exception {
        createUser("+919000000001", null, null);
        send(otpRequest("+919000000001"));
        var login = send(otpVerify("+919000000001", lastCode()));
        assertThat(login.statusCode()).isEqualTo(200);
        secrets.add(cookie(login));
        String accessToken = jsonMapper.readTree(login.body()).get("accessToken").asString();
        JsonNode body =
                jsonMapper.readTree(
                        send(request(MeController.PATH)
                                        .header("Authorization", "Bearer " + accessToken))
                                .body());
        assertThat(body.get("email").isNull()).isTrue();
        assertThat(body.get("hasPassword").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------------------------------
    // CSRF
    // ---------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"", "https://evil.example", "http://www.example.com", "null", "SELF"})
    void everyAddressThatSetsTheCookieRefusesOtherWebsites(String origin) throws Exception {
        var login = send(passwordLogin(PHONE, PASSWORD));
        String refreshToken = cookie(login);
        String accessToken = jsonMapper.readTree(login.body()).get("accessToken").asString();
        secrets.add(accessToken);
        send(otpRequest(PHONE));
        String code = lastCode();
        String sent = origin.equals("SELF") ? "http://127.0.0.1:" + port : origin;

        List<HttpRequest.Builder> requests =
                List.of(
                        json(post(LoginController.PASSWORD), passwordBody(PHONE, PASSWORD), null),
                        json(
                                post(LoginController.OTP_REQUEST),
                                "{\"phone\":\"" + PHONE + "\"}",
                                null),
                        json(
                                post(LoginController.OTP_VERIFY),
                                "{\"phone\":\"" + PHONE + "\",\"code\":\"" + code + "\"}",
                                null),
                        withCookie(post(LoginController.LOGOUT_ALL), refreshToken)
                                .header("Authorization", "Bearer " + accessToken),
                        withCookie(post(AuthController.REFRESH), refreshToken),
                        withCookie(post(AuthController.LOGOUT), refreshToken),
                        json(post("/api/v1/auth/sign-up/start"), "{}", null));
        for (HttpRequest.Builder request : requests) {
            if (!sent.isEmpty()) {
                request.header("Origin", sent);
            }
            var response = send(request);
            assertProblem(response, 403);
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
            assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
        }
        assertThat(sessionRows.findAll())
                .singleElement()
                .satisfies(session -> assertThat(session.getRevokedAt()).isNull());
        assertThat(sender.sent).hasSize(1);
        // The code was not used by the refused check.
        var stillWorks = send(otpVerify(PHONE, code));
        assertThat(stillWorks.statusCode()).isEqualTo(200);
        secrets.add(cookie(stillWorks));
    }

    @Test
    void theWebsiteMayAskBeforeLoggingIn() throws Exception {
        for (String path : List.of(LoginController.PASSWORD, LoginController.OTP_VERIFY)) {
            var preflight =
                    send(
                            request(path)
                                    .method("OPTIONS", BodyPublishers.noBody())
                                    .header("Origin", WEBSITE)
                                    .header("Access-Control-Request-Method", "POST")
                                    .header("Access-Control-Request-Headers", "content-type"));
            assertThat(preflight.statusCode()).isEqualTo(200);
            assertThat(header(preflight, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
            assertThat(header(preflight, "Access-Control-Allow-Credentials")).isEqualTo("true");
            assertThat(header(preflight, "Access-Control-Allow-Methods")).isEqualTo("POST");
        }
        var logoutAll =
                send(
                        request(LoginController.LOGOUT_ALL)
                                .method("OPTIONS", BodyPublishers.noBody())
                                .header("Origin", WEBSITE)
                                .header("Access-Control-Request-Method", "POST")
                                .header("Access-Control-Request-Headers", "authorization"));
        assertThat(logoutAll.statusCode()).isEqualTo(200);
        assertThat(header(logoutAll, "Access-Control-Allow-Headers"))
                .containsIgnoringCase("authorization");

        // The website can read Retry-After for its timer.
        for (int i = 0; i < 5; i++) {
            send(passwordLogin(PHONE, WRONG));
        }
        var locked = send(passwordLogin(PHONE, WRONG));
        assertThat(header(locked, "Access-Control-Expose-Headers")).contains("Retry-After");
    }

    @Test
    void anOldAccessTokenDoesNotStopALogin() throws Exception {
        var response =
                send(
                        passwordLogin(PHONE, PASSWORD)
                                .header("Authorization", "Bearer expired.or.invalid"));
        assertThat(response.statusCode()).isEqualTo(200);
        secrets.add(cookie(response));
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private UserAccount createUser(String phone, String email, String hash) {
        UserAccount account = new UserAccount("Asha Kumar", phone, clock.instant());
        if (email != null) {
            account.changeEmail(email, clock.instant());
        }
        if (hash != null) {
            account.changePasswordHash(hash, clock.instant());
        }
        return users.save(account);
    }

    private int failedCount() {
        return jdbc.sql("select failed_login_count from users where id = :id")
                .param("id", user.getId())
                .query(Integer.class)
                .single();
    }

    private Instant lockedUntil() {
        OffsetDateTime until =
                jdbc.sql("select locked_until from users where id = :id")
                        .param("id", user.getId())
                        .query(OffsetDateTime.class)
                        .optional()
                        .orElse(null);
        return until == null ? null : until.toInstant();
    }

    private List<JsonNode> auditDetails(String type) {
        return jdbc
                .sql("select detail::text from audit_events where type = :type order by id")
                .param("type", type)
                .query(String.class)
                .list()
                .stream()
                .map(jsonMapper::readTree)
                .toList();
    }

    private String lastCode() {
        assertThat(sender.sent).isNotEmpty();
        String code = sender.sent.getLast().code();
        secrets.add(code);
        return code;
    }

    private void assertLocked(HttpResponse<String> response, long seconds) throws Exception {
        assertProblem(response, 429);
        assertThat(header(response, "Retry-After")).isEqualTo(Long.toString(seconds));
        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.get("reason").asString()).isEqualTo("password-login-paused");
        assertThat(body.get("retryAfter").asLong()).isEqualTo(seconds);
        assertThat(body.get("detail").asString()).contains("code sent to your phone");
    }

    private interface Call {
        HttpResponse<String> run() throws Exception;
    }

    private static List<HttpResponse<String>> parallel(int count, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return call.run();
                                }));
            }
            start.countDown();
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> future : futures) {
                answers.add(future.get());
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }

    private String cookie(HttpResponse<String> response) {
        Matcher cookie = SET_COOKIE.matcher(header(response, "Set-Cookie"));
        assertThat(cookie.matches()).as(header(response, "Set-Cookie")).isTrue();
        assertThat(Long.parseLong(cookie.group(2))).isEqualTo(Duration.ofDays(30).toSeconds());
        secrets.add(cookie.group(1));
        return cookie.group(1);
    }

    private ObjectNode withoutRequestId(HttpResponse<String> response) {
        ObjectNode body = (ObjectNode) jsonMapper.readTree(response.body());
        body.remove("requestId");
        body.remove("instance");
        return body;
    }

    private String passwordBody(String identifier, String password) {
        return jsonMapper.writeValueAsString(
                Map.of("identifier", identifier, "password", password));
    }

    private HttpRequest.Builder passwordLogin(String identifier, String password) {
        return json(post(LoginController.PASSWORD), passwordBody(identifier, password));
    }

    private HttpRequest.Builder otpRequest(String phone) {
        return json(
                post(LoginController.OTP_REQUEST),
                jsonMapper.writeValueAsString(Map.of("phone", phone)));
    }

    private HttpRequest.Builder otpVerify(String phone, String code) {
        return json(
                post(LoginController.OTP_VERIFY),
                jsonMapper.writeValueAsString(Map.of("phone", phone, "code", code)));
    }

    private HttpRequest.Builder json(HttpRequest.Builder request, String body) {
        return json(request, body, WEBSITE);
    }

    private HttpRequest.Builder json(HttpRequest.Builder request, String body, String origin) {
        HttpRequest.Builder built =
                request.header("Content-Type", "application/json")
                        .header("User-Agent", "Mozilla/5.0 (test)")
                        .POST(BodyPublishers.ofString(body));
        return origin == null ? built : built.header("Origin", origin);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private HttpRequest.Builder post(String path) {
        return request(path).POST(BodyPublishers.noBody());
    }

    private static HttpRequest.Builder withCookie(HttpRequest.Builder request, String token) {
        return request.header("Cookie", RefreshCookie.NAME + "=" + token);
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private static String header(HttpResponse<?> response, String name) {
        assertThat(response.headers().allValues(name)).as(name).hasSize(1);
        return response.headers().allValues(name).getFirst();
    }

    private void assertProblem(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        assertThat(response.body())
                .contains("\"status\":" + status)
                .contains("\"requestId\":\"" + header(response, "X-Request-Id") + "\"");
        synchronized (secrets) {
            for (String secret : secrets) {
                assertThat(response.body()).doesNotContain(secret);
            }
        }
        assertThat(response.body()).doesNotContain(PHONE, "9876543210", "argon2");
    }

    private void assertNoSecretIn(CapturedOutput output) {
        String log = output.toString();
        synchronized (secrets) {
            for (String secret : secrets) {
                assertThat(log).doesNotContain(secret);
            }
        }
        assertThat(log)
                .doesNotContain(PHONE)
                .doesNotContain("9876543210")
                .doesNotContainIgnoringCase(EMAIL)
                .doesNotContain(RefreshCookie.NAME + "=");
    }
}
