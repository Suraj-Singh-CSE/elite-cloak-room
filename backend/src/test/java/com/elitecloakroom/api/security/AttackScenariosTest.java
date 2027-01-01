package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.account.AccountController;
import com.elitecloakroom.api.account.ForgotPasswordController;
import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.login.LoginController;
import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpSender;
import com.elitecloakroom.api.ratelimit.RateLimit;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.signup.SignUpController;
import com.elitecloakroom.api.user.MeController;
import com.elitecloakroom.api.user.PhoneNumber;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserRole;
import com.elitecloakroom.api.user.UserStatus;
import com.elitecloakroom.api.web.ClientIp;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.MACSigner;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The whole login system attacked like a tester would, over real HTTP, against a real PostgreSQL
 * and Redis, with the settings of production (the 400 ms floors included). Each test is named after
 * an attack and checks the defence end to end, across the addresses it touches. The detailed tests
 * of each part are in {@code SignUpEndpointsTest}, {@code LoginEndpointsTest}, {@code
 * AuthEndpointsTest}, {@code ChangePasswordTest} and {@code ForgotPasswordTest}; this class is the
 * list of attacks that docs/security.md ("Attack scenarios") points to.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com")
@Import({TestClockConfiguration.class, AttackScenariosTest.Sender.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class AttackScenariosTest {

    private static final String WEBSITE = "https://www.example.com";
    private static final String NAME = "Asha Kumar";
    private static final String PHONE = "+919876543210";
    private static final String NATIONAL = "9876543210";
    private static final String EMAIL = "asha.kumar@example.in";
    private static final String PASSWORD = "Correct#Horse1";
    private static final String WRONG = "Wrong#Horse1";

    /** Masked like {@link #PHONE} ({@code +91********10}), so even that part of a body is equal. */
    private static final String UNKNOWN_PHONE = "9123456710";

    private static final String UNKNOWN_EMAIL = "nobody.here@example.in";
    private static final Duration FLOOR = Duration.ofMillis(400);
    private static final InetAddress LOCALHOST = InetAddress.getLoopbackAddress();

    private static final Pattern REFRESH_COOKIE =
            Pattern.compile("__Secure-ecr_refresh=([A-Za-z0-9_-]{43});");

    /** Keeps the codes instead of sending them. */
    static class CapturingSender implements OtpSender {

        record Sent(String phone, OtpPurpose purpose, String code) {}

        final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
            sent.add(new Sent(phone.e164(), purpose, code));
        }

        String lastCode(String phone, OtpPurpose purpose) {
            synchronized (sent) {
                return sent.reversed().stream()
                        .filter(code -> code.phone().equals(phone) && code.purpose() == purpose)
                        .findFirst()
                        .orElseThrow()
                        .code();
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Sender {
        @Bean
        @Primary
        CapturingSender attackCapturingSender() {
            return new CapturingSender();
        }
    }

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort private int port;
    @Autowired private UserAccountRepository users;
    @Autowired private PasswordHasher hasher;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private CapturingSender sender;
    @Autowired private RateLimiter rateLimiter;
    @Autowired private JwtKeys jwtKeys;

    private UserAccount user;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
        clock.set(TestClockConfiguration.START);
        sender.sent.clear();
        user = new UserAccount(NAME, PHONE, clock.instant());
        user.markPhoneVerified(clock.instant());
        user.changeEmail(EMAIL, clock.instant());
        user.changePasswordHash(hasher.hash(PASSWORD), clock.instant());
        user.acceptTerms(clock.instant());
        user = users.save(user);
    }

    // =========================================================================================
    // OTP guessing
    // =========================================================================================

    @Test
    void otpGuessingOnSignUpKillsTheCodeAfterFiveWrongTries() throws Exception {
        String phone = "+919123456781";
        assertThat(send(SignUpController.START, startBody(phone, null)).statusCode())
                .isEqualTo(202);
        String code = sender.lastCode(phone, OtpPurpose.SIGN_UP);

        List<HttpResponse<String>> wrong = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            wrong.add(send(SignUpController.VERIFY, Map.of("phone", phone, "code", other(code))));
        }
        var rightAfterwards = send(SignUpController.VERIFY, Map.of("phone", phone, "code", code));

        assertAllTheSame(wrong, rightAfterwards, 400, "code-not-accepted");
    }

    @Test
    void otpGuessingOnLoginKillsTheCodeAfterFiveWrongTries() throws Exception {
        assertThat(send(LoginController.OTP_REQUEST, Map.of("phone", PHONE)).statusCode())
                .isEqualTo(202);
        String code = sender.lastCode(PHONE, OtpPurpose.LOGIN);

        List<HttpResponse<String>> wrong = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            wrong.add(
                    send(LoginController.OTP_VERIFY, Map.of("phone", PHONE, "code", other(code))));
        }
        var rightAfterwards =
                send(LoginController.OTP_VERIFY, Map.of("phone", PHONE, "code", code));

        assertAllTheSame(wrong, rightAfterwards, 401, "code-not-accepted");
        assertThat(rightAfterwards.headers().allValues("Set-Cookie")).isEmpty();
    }

    @Test
    void otpGuessingOnForgotPasswordKillsTheCodeAfterFiveWrongTries() throws Exception {
        assertThat(send(ForgotPasswordController.REQUEST, Map.of("identifier", PHONE)).statusCode())
                .isEqualTo(202);
        String code = sender.lastCode(PHONE, OtpPurpose.RESET_PASSWORD);

        List<HttpResponse<String>> wrong = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            wrong.add(
                    send(
                            ForgotPasswordController.VERIFY,
                            Map.of("identifier", PHONE, "code", other(code))));
        }
        var rightAfterwards =
                send(ForgotPasswordController.VERIFY, Map.of("identifier", PHONE, "code", code));

        assertAllTheSame(wrong, rightAfterwards, 400, "code-not-accepted");
    }

    @Test
    void otpGuessingAcrossManyPhonesIsStoppedByTheLimitPerAddress() throws Exception {
        // A code really waits for this phone; the guesser tries it only after 30 other phones.
        assertThat(send(LoginController.OTP_REQUEST, Map.of("phone", PHONE)).statusCode())
                .isEqualTo(202);
        String code = sender.lastCode(PHONE, OtpPurpose.LOGIN);

        // 30 checks per address and hour, for every phone and every flow together.
        for (int i = 0; i < 30; i++) {
            String phone = "+91912345%04d".formatted(i);
            var guess = send(LoginController.OTP_VERIFY, Map.of("phone", phone, "code", "123456"));
            assertThat(guess.statusCode()).isEqualTo(401);
        }

        var login = send(LoginController.OTP_VERIFY, Map.of("phone", PHONE, "code", code));
        assertProblem(login, 429, "too-many-attempts");
        assertThat(Long.parseLong(header(login, "Retry-After"))).isPositive();
        assertThat(login.headers().allValues("Set-Cookie")).isEmpty();

        // The same limit covers the sign-up and "Forgot password" checks.
        var signUp = send(SignUpController.VERIFY, Map.of("phone", UNKNOWN_PHONE, "code", code));
        assertProblem(signUp, 429, "too-many-attempts");
        var forgot =
                send(
                        ForgotPasswordController.VERIFY,
                        Map.of("identifier", UNKNOWN_PHONE, "code", code));
        assertProblem(forgot, 429, "too-many-attempts");

        // A refused check counted no try: the code still works from another address (simulated
        // here by forgetting the limits of this one).
        redis.delete(redis.keys(TestRedis.PREFIX + "rl:*"));
        assertThat(
                        send(LoginController.OTP_VERIFY, Map.of("phone", PHONE, "code", code))
                                .statusCode())
                .isEqualTo(200);
    }

    // =========================================================================================
    // Account enumeration
    // =========================================================================================

    @Test
    void accountEnumerationThroughSignUpLearnsNothing() throws Exception {
        // Step 1 with a registered and a new number (and email), then again at once (cooldown).
        var known = timed(SignUpController.START, startBody(PHONE, EMAIL));
        var unknown =
                timed(SignUpController.START, startBody("+91" + UNKNOWN_PHONE, UNKNOWN_EMAIL));
        assertSameAnswer(known.response(), unknown.response(), 202);
        assertAtLeastTheFloor(known, unknown);

        var knownAgain = timed(SignUpController.START, startBody(PHONE, EMAIL));
        var unknownAgain =
                timed(SignUpController.START, startBody("+91" + UNKNOWN_PHONE, UNKNOWN_EMAIL));
        assertSameAnswer(knownAgain.response(), unknownAgain.response(), 429);
        assertAtLeastTheFloor(knownAgain, unknownAgain);

        var knownResend = timed(SignUpController.RESEND, Map.of("phone", PHONE));
        var unknownResend = timed(SignUpController.RESEND, Map.of("phone", UNKNOWN_PHONE));
        assertSameAnswer(knownResend.response(), unknownResend.response(), 429);
        assertAtLeastTheFloor(knownResend, unknownResend);

        // Step 2: no code was sent to the registered number; both get the one answer.
        assertSameAnswer(
                send(SignUpController.VERIFY, Map.of("phone", PHONE, "code", "123456")),
                send(SignUpController.VERIFY, Map.of("phone", UNKNOWN_PHONE, "code", "123456")),
                400);

        assertThat(sender.sent).extracting(CapturingSender.Sent::phone).doesNotContain(PHONE);
    }

    @Test
    void accountEnumerationThroughLoginLearnsNothing() throws Exception {
        // Password: by phone and by email.
        assertSameAnswer(
                send(LoginController.PASSWORD, passwordBody(PHONE, WRONG)),
                send(LoginController.PASSWORD, passwordBody(UNKNOWN_PHONE, WRONG)),
                401);
        assertSameAnswer(
                send(LoginController.PASSWORD, passwordBody(EMAIL, WRONG)),
                send(LoginController.PASSWORD, passwordBody(UNKNOWN_EMAIL, WRONG)),
                401);

        // Code request, then again at once (cooldown).
        var known = timed(LoginController.OTP_REQUEST, Map.of("phone", PHONE));
        var unknown = timed(LoginController.OTP_REQUEST, Map.of("phone", UNKNOWN_PHONE));
        assertSameAnswer(known.response(), unknown.response(), 202);
        assertAtLeastTheFloor(known, unknown);
        var knownAgain = timed(LoginController.OTP_REQUEST, Map.of("phone", PHONE));
        var unknownAgain = timed(LoginController.OTP_REQUEST, Map.of("phone", UNKNOWN_PHONE));
        assertSameAnswer(knownAgain.response(), unknownAgain.response(), 429);
        assertThat(json(knownAgain.response()).get("reason").asString())
                .isEqualTo("resend-cooldown");
        assertAtLeastTheFloor(knownAgain, unknownAgain);

        // Code check: a wrong code for the registered number, any code for the other.
        String code = sender.lastCode(PHONE, OtpPurpose.LOGIN);
        assertSameAnswer(
                send(LoginController.OTP_VERIFY, Map.of("phone", PHONE, "code", other(code))),
                send(LoginController.OTP_VERIFY, Map.of("phone", UNKNOWN_PHONE, "code", code)),
                401);
    }

    @Test
    void accountEnumerationThroughForgotPasswordLearnsNothing() throws Exception {
        for (String[] pair :
                new String[][] {
                    {PHONE, UNKNOWN_PHONE}, {"  ASHA.Kumar@example.in ", UNKNOWN_EMAIL}
                }) {
            var known = timed(ForgotPasswordController.REQUEST, Map.of("identifier", pair[0]));
            var unknown = timed(ForgotPasswordController.REQUEST, Map.of("identifier", pair[1]));
            assertSameAnswer(known.response(), unknown.response(), 202);
            assertAtLeastTheFloor(known, unknown);

            var knownAgain = timed(ForgotPasswordController.REQUEST, Map.of("identifier", pair[0]));
            var unknownAgain =
                    timed(ForgotPasswordController.REQUEST, Map.of("identifier", pair[1]));
            assertSameAnswer(knownAgain.response(), unknownAgain.response(), 429);
            assertAtLeastTheFloor(knownAgain, unknownAgain);

            var knownCheck =
                    timed(
                            ForgotPasswordController.VERIFY,
                            Map.of("identifier", pair[0], "code", "000000"));
            var unknownCheck =
                    timed(
                            ForgotPasswordController.VERIFY,
                            Map.of("identifier", pair[1], "code", "000000"));
            assertSameAnswer(knownCheck.response(), unknownCheck.response(), 400);
            assertAtLeastTheFloor(knownCheck, unknownCheck);
        }
        // An email address never shows the number of its account.
        JsonNode byEmail =
                json(send(ForgotPasswordController.REQUEST, Map.of("identifier", "a@b.in")));
        assertThat(byEmail.get("codeSentTo").isNull()).isTrue();
    }

    /**
     * Finding of part 2.9: "Forgot password" used the limits of the OTP service (per client address
     * and per phone, shared with login and sign-up) only for a number or email with an account. The
     * next login from the same address, or for the same number, then told the two apart. The
     * earlier requests from this address (or for this number) are counted straight into the limiter
     * here, so that only one request remains.
     */
    @Test
    void accountEnumerationThroughTheSharedOtpLimitsLearnsNothing() throws Exception {
        // Per client address, for a code request: an email with and one without an account.
        assertThat(nextLoginRequestAfterForgot(EMAIL, this::fillOtpRequestsPerAddress))
                .isEqualTo(
                        nextLoginRequestAfterForgot(
                                UNKNOWN_EMAIL, this::fillOtpRequestsPerAddress));
        // Per client address, for a code request: a number with and one without an account.
        assertThat(nextLoginRequestAfterForgot(PHONE, this::fillOtpRequestsPerAddress))
                .isEqualTo(
                        nextLoginRequestAfterForgot(
                                UNKNOWN_PHONE, this::fillOtpRequestsPerAddress));
        // Per phone: the reset code counts for the number, with or without an account.
        assertThat(nextLoginRequestAfterForgot(PHONE, PHONE, () -> fillOtpRequestsPerPhone(PHONE)))
                .isEqualTo(
                        nextLoginRequestAfterForgot(
                                UNKNOWN_PHONE,
                                UNKNOWN_PHONE,
                                () -> fillOtpRequestsPerPhone("+91" + UNKNOWN_PHONE)))
                .startsWith("429");

        // Per client address, for a check: an email with and one without an account.
        assertThat(nextLoginCheckAfterForgotCheck(EMAIL))
                .isEqualTo(nextLoginCheckAfterForgotCheck(UNKNOWN_EMAIL));
    }

    // =========================================================================================
    // Password guessing
    // =========================================================================================

    @Test
    void passwordGuessingPausesPasswordLoginButNeverLocksTheOwnerOut() throws Exception {
        // The owner is logged in on another device before the attack.
        String ownerCookie = cookie(send(LoginController.PASSWORD, passwordBody(PHONE, PASSWORD)));

        List<HttpResponse<String>> known = new ArrayList<>();
        List<HttpResponse<String>> unknown = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            known.add(send(LoginController.PASSWORD, passwordBody(PHONE, WRONG)));
            unknown.add(send(LoginController.PASSWORD, passwordBody(UNKNOWN_PHONE, WRONG)));
        }
        for (int i = 0; i < 4; i++) {
            assertSameAnswer(known.get(i), unknown.get(i), 401);
        }
        // The fifth pauses password login, for the account and for the unknown number alike.
        assertSameAnswer(known.get(4), unknown.get(4), 429);
        assertThat(json(known.get(4)).get("reason").asString()).isEqualTo("password-login-paused");
        assertThat(header(known.get(4), "Retry-After")).isEqualTo("900");
        assertThat(auditTypes()).containsOnlyOnce("ACCOUNT_LOCKED");

        // While paused, even the right password is refused, and nothing is counted.
        Map<String, Object> before = lockRow();
        clock.advance(Duration.ofMinutes(1));
        for (String password : List.of(PASSWORD, WRONG, WRONG)) {
            var paused = send(LoginController.PASSWORD, passwordBody(PHONE, password));
            assertProblem(paused, 429, "password-login-paused");
            assertThat(paused.headers().allValues("Set-Cookie")).isEmpty();
        }
        assertThat(lockRow()).isEqualTo(before);
        assertThat(before.get("failed_login_count")).isEqualTo(5);

        // The owner's existing login still refreshes (no denial of service).
        var refreshed = send(withCookie(post(AuthController.REFRESH, null), ownerCookie));
        assertThat(refreshed.statusCode()).isEqualTo(200);

        // And a login with a code still works, and ends the pause.
        assertThat(send(LoginController.OTP_REQUEST, Map.of("phone", PHONE)).statusCode())
                .isEqualTo(202);
        var otp =
                send(
                        LoginController.OTP_VERIFY,
                        Map.of("phone", PHONE, "code", sender.lastCode(PHONE, OtpPurpose.LOGIN)));
        assertThat(otp.statusCode()).isEqualTo(200);
        assertThat(lockRow().get("failed_login_count")).isEqualTo(0);
        assertThat(lockRow().get("locked_until")).isNull();
    }

    // =========================================================================================
    // Stolen refresh token
    // =========================================================================================

    @Test
    void aStolenRefreshTokenUsedAfterRotationEndsTheWholeLogin() throws Exception {
        String stolen = cookie(send(LoginController.PASSWORD, passwordBody(PHONE, PASSWORD)));
        // The victim refreshes: the stolen token is now rotated.
        String victims = cookie(send(withCookie(post(AuthController.REFRESH, null), stolen)));

        // The thief uses it after the grace window of two tabs (5 seconds).
        clock.advance(Duration.ofSeconds(6));
        var thief = send(withCookie(post(AuthController.REFRESH, null), stolen));
        assertProblem(thief, 401, null);
        assertThat(thief.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(auditTypes()).containsOnlyOnce("REFRESH_TOKEN_REUSED");
        assertThat(
                        jdbc.sql(
                                        "select count(*) from sessions where user_id = :id and"
                                                + " revoked_at is null")
                                .param("id", user.getId())
                                .query(Long.class)
                                .single())
                .isZero();

        // Neither the victim's token nor the stolen one works any more.
        assertProblem(send(withCookie(post(AuthController.REFRESH, null), victims)), 401, null);
        assertProblem(send(withCookie(post(AuthController.REFRESH, null), stolen)), 401, null);
    }

    @Test
    void aStolenSessionEndsWithLogoutOnAllDevicesOrAPasswordChangeOrReset() throws Exception {
        // Log out on all devices: every login of the account ends.
        Login laptop = login();
        Login stolen = login();
        var all =
                send(
                        withCookie(post(LoginController.LOGOUT_ALL, null), laptop.cookie())
                                .header("Authorization", "Bearer " + laptop.accessToken()));
        assertThat(all.statusCode()).isEqualTo(204);
        assertProblem(refresh(stolen.cookie()), 401, null);
        assertProblem(refresh(laptop.cookie()), 401, null);

        // A password change: every other login ends, the one that asked stays.
        Login phone = login();
        Login thief = login();
        var change =
                send(
                        post(
                                        AccountController.PASSWORD,
                                        Map.of(
                                                "currentPassword",
                                                PASSWORD,
                                                "newPassword",
                                                "Brand-new#2"))
                                .header("Authorization", "Bearer " + phone.accessToken()));
        assertThat(change.statusCode()).isEqualTo(204);
        assertProblem(refresh(thief.cookie()), 401, null);
        assertThat(refresh(phone.cookie()).statusCode()).isEqualTo(200);

        // A reset: every login ends, also the one of the device that asked.
        Login other = login("Brand-new#2");
        send(ForgotPasswordController.REQUEST, Map.of("identifier", EMAIL));
        var verified =
                send(
                        ForgotPasswordController.VERIFY,
                        Map.of(
                                "identifier",
                                EMAIL,
                                "code",
                                sender.lastCode(PHONE, OtpPurpose.RESET_PASSWORD)));
        assertThat(verified.statusCode()).isEqualTo(200);
        var reset =
                send(
                        ForgotPasswordController.RESET,
                        Map.of(
                                "ticket",
                                json(verified).get("ticket").asString(),
                                "newPassword",
                                "Third-pass#3"));
        assertThat(reset.statusCode()).isEqualTo(204);
        assertProblem(refresh(other.cookie()), 401, null);
    }

    // =========================================================================================
    // CSRF
    // =========================================================================================

    @Test
    void csrfFromAnotherWebsiteIsRefusedOnEveryAddressThatUsesTheCookie() throws Exception {
        Login owner = login();
        long sessionsBefore = count("sessions");
        List<String> addresses =
                List.of(
                        AuthController.REFRESH,
                        AuthController.LOGOUT,
                        LoginController.LOGOUT_ALL,
                        LoginController.PASSWORD,
                        LoginController.OTP_REQUEST,
                        LoginController.OTP_VERIFY,
                        SignUpController.START,
                        SignUpController.RESEND,
                        SignUpController.VERIFY,
                        SignUpController.COMPLETE,
                        ForgotPasswordController.REQUEST,
                        ForgotPasswordController.VERIFY,
                        ForgotPasswordController.RESET);
        Map<String, UnaryOperator<HttpRequest.Builder>> origins = new LinkedHashMap<>();
        origins.put("no Origin", request -> request);
        for (String origin :
                List.of(
                        "https://evil.example",
                        "null",
                        "https://www.example.com.evil.example",
                        "https://evil-www.example.com",
                        "https://www.example.co",
                        "http://www.example.com",
                        "https://www.example.com:8443",
                        "https://www.example.com/",
                        "HTTPS://WWW.EXAMPLE.COM",
                        "https://www.example.com@evil.example")) {
            origins.put(origin, request -> request.header("Origin", origin));
        }
        origins.put(
                "two Origin headers",
                request ->
                        request.header("Origin", WEBSITE).header("Origin", "https://evil.example"));
        origins.put(
                "two Origin headers, the website second",
                request ->
                        request.header("Origin", "https://evil.example").header("Origin", WEBSITE));

        for (String address : addresses) {
            for (Map.Entry<String, UnaryOperator<HttpRequest.Builder>> origin :
                    origins.entrySet()) {
                String what = address + " with " + origin.getKey();
                HttpRequest.Builder request =
                        HttpRequest.newBuilder(uri(address))
                                .header("Content-Type", "application/json")
                                .header("Cookie", RefreshCookie.NAME + "=" + owner.cookie())
                                .header("Authorization", "Bearer " + owner.accessToken())
                                .POST(BodyPublishers.ofString(bodyFor(address)));
                var answer = send(origin.getValue().apply(request));
                assertThat(answer.statusCode()).as(what).isEqualTo(403);
                assertThat(answer.headers().allValues("Set-Cookie")).as(what).isEmpty();
                // No other website may read the answer. Spring's CORS check compares origins
                // without case and a trailing slash, so it may echo such a spelling of the
                // website; the Origin check still refuses it, and browsers never send one.
                assertThat(answer.headers().allValues("Access-Control-Allow-Origin"))
                        .as(what)
                        .allSatisfy(
                                allowed ->
                                        assertThat(allowed.toLowerCase().replaceAll("/$", ""))
                                                .isEqualTo(WEBSITE));
            }

            // A preflight from another website gets no permission, least of all for cookies.
            var preflight =
                    send(
                            HttpRequest.newBuilder(uri(address))
                                    .method("OPTIONS", BodyPublishers.noBody())
                                    .header("Origin", "https://evil.example")
                                    .header("Access-Control-Request-Method", "POST")
                                    .header(
                                            "Access-Control-Request-Headers",
                                            "content-type,authorization"));
            assertThat(preflight.statusCode()).as(address).isEqualTo(403);
            assertThat(preflight.headers().allValues("Access-Control-Allow-Credentials"))
                    .as(address)
                    .isEmpty();
            assertThat(preflight.headers().allValues("Access-Control-Allow-Origin"))
                    .as(address)
                    .isEmpty();
        }

        // Nothing happened: no code, no account, no new or ended session.
        assertThat(sender.sent).isEmpty();
        assertThat(count("users")).isOne();
        assertThat(count("sessions")).isEqualTo(sessionsBefore);
        assertThat(refresh(owner.cookie()).statusCode()).isEqualTo(200);

        // The website itself gets its preflight with credentials.
        var own =
                send(
                        HttpRequest.newBuilder(uri(AuthController.REFRESH))
                                .method("OPTIONS", BodyPublishers.noBody())
                                .header("Origin", WEBSITE)
                                .header("Access-Control-Request-Method", "POST"));
        assertThat(own.statusCode()).isEqualTo(200);
        assertThat(header(own, "Access-Control-Allow-Credentials")).isEqualTo("true");
        assertThat(header(own, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
    }

    // =========================================================================================
    // Token tampering
    // =========================================================================================

    @Test
    void tamperedTokensAreRefused() throws Exception {
        Login login = login();
        String good = login.accessToken();
        Map<String, Object> claims = claimsOf(good);
        byte[] key = jwtKeys.current().toByteArray();
        byte[] otherKey = new byte[32];
        new SecureRandom().nextBytes(otherKey);
        long now = clock.instant().getEpochSecond();

        // Signed again with the real key and the same claims: accepted, so the refusals below come
        // from what was changed, not from how the test signs.
        assertThat(me(sign(key, JWSAlgorithm.HS256, AccessTokens.TYPE, claims)).statusCode())
                .isEqualTo(200);

        Map<String, String> tampered = new LinkedHashMap<>();
        tampered.put("alg none", unsigned(claims));
        tampered.put("wrong key", sign(otherKey, JWSAlgorithm.HS256, AccessTokens.TYPE, claims));
        tampered.put(
                "expired",
                sign(
                        key,
                        JWSAlgorithm.HS256,
                        AccessTokens.TYPE,
                        with(claims, "iat", now - 1000, "nbf", now - 1000, "exp", now - 60)));
        tampered.put(
                "not yet valid",
                sign(key, JWSAlgorithm.HS256, AccessTokens.TYPE, with(claims, "nbf", now + 120)));
        tampered.put(
                "wrong audience",
                sign(
                        key,
                        JWSAlgorithm.HS256,
                        AccessTokens.TYPE,
                        with(claims, "aud", List.of("someone-else"))));
        tampered.put(
                "wrong issuer",
                sign(
                        key,
                        JWSAlgorithm.HS256,
                        AccessTokens.TYPE,
                        with(claims, "iss", "https://evil.example")));
        tampered.put("another type", sign(key, JWSAlgorithm.HS256, "JWT", claims));
        tampered.put("payload changed", withPayload(good, with(claims, "role", "ADMIN")));
        tampered.put(
                "payload changed, other user",
                withPayload(good, with(claims, "sub", UUID.randomUUID().toString())));
        tampered.put("signature cut off", good.substring(0, good.lastIndexOf('.') + 1));
        tampered.put("the refresh token", login.cookie());

        for (Map.Entry<String, String> token : tampered.entrySet()) {
            var answer = me(token.getValue());
            assertThat(answer.statusCode()).as(token.getKey()).isEqualTo(401);
            assertThat(header(answer, "WWW-Authenticate")).as(token.getKey()).startsWith("Bearer");
        }
        // An access token where the refresh token belongs.
        assertProblem(refresh(good), 401, null);
        // The same token after 15 minutes and the clock skew.
        clock.advance(Duration.ofMinutes(15).plusSeconds(31));
        assertThat(me(good).statusCode()).isEqualTo(401);
    }

    // =========================================================================================
    // Secrets hygiene
    // =========================================================================================

    @Test
    void secretsNeverReachTheLogProblemsRedisOrTheAuditLog(CapturedOutput output) throws Exception {
        String phone = "+919988776655";
        String email = "ravi.sharma@example.in";
        String first = "First-pass#1";
        String second = "Second-pass#2";
        String third = "Third-pass#3";
        List<String> secrets = new ArrayList<>(List.of(first, second, third, WRONG));
        List<HttpResponse<String>> problems = new ArrayList<>();

        // Sign-up, with a wrong code and a password that breaks the rules on the way.
        send(SignUpController.START, startBody(phone, email));
        String signUpCode = sender.lastCode(phone, OtpPurpose.SIGN_UP);
        secrets.add(signUpCode);
        problems.add(
                send(SignUpController.VERIFY, Map.of("phone", phone, "code", other(signUpCode))));
        var verified = send(SignUpController.VERIFY, Map.of("phone", phone, "code", signUpCode));
        String ticket = json(verified).get("ticket").asString();
        secrets.add(ticket);
        Map<String, Object> complete = completeBody(ticket, phone, email, "short");
        problems.add(send(SignUpController.COMPLETE, complete));
        complete.put("password", first);
        var created = send(SignUpController.COMPLETE, complete);
        assertThat(created.statusCode()).isEqualTo(201);
        Login signedUp = loginOf(created);
        secrets.addAll(List.of(signedUp.cookie(), signedUp.accessToken()));
        problems.add(send(withCookie(post(AuthController.LOGOUT, null), signedUp.cookie())));

        // Login: a wrong password, then the right one by email, then a code.
        problems.add(send(LoginController.PASSWORD, passwordBody(phone, WRONG)));
        Login byPassword = loginOf(send(LoginController.PASSWORD, passwordBody(email, first)));
        secrets.addAll(List.of(byPassword.cookie(), byPassword.accessToken()));
        send(LoginController.OTP_REQUEST, Map.of("phone", phone));
        String loginCode = sender.lastCode(phone, OtpPurpose.LOGIN);
        secrets.add(loginCode);
        problems.add(
                send(LoginController.OTP_VERIFY, Map.of("phone", phone, "code", other(loginCode))));
        Login byCode =
                loginOf(
                        send(
                                LoginController.OTP_VERIFY,
                                Map.of("phone", phone, "code", loginCode)));
        secrets.addAll(List.of(byCode.cookie(), byCode.accessToken()));
        var refreshed = refresh(byCode.cookie());
        Login rotated = loginOf(refreshed);
        secrets.addAll(List.of(rotated.cookie(), rotated.accessToken()));
        problems.add(me(byCode.accessToken() + "x"));

        // Change the password, with a wrong current one first.
        problems.add(
                send(
                        post(
                                        AccountController.PASSWORD,
                                        Map.of("currentPassword", WRONG, "newPassword", second))
                                .header("Authorization", "Bearer " + rotated.accessToken())));
        var changed =
                send(
                        post(
                                        AccountController.PASSWORD,
                                        Map.of("currentPassword", first, "newPassword", second))
                                .header("Authorization", "Bearer " + rotated.accessToken()));
        assertThat(changed.statusCode()).isEqualTo(204);

        // Forgot password, by email, with a wrong code and a broken rule on the way.
        send(ForgotPasswordController.REQUEST, Map.of("identifier", email));
        String resetCode = sender.lastCode(phone, OtpPurpose.RESET_PASSWORD);
        secrets.add(resetCode);
        problems.add(
                send(
                        ForgotPasswordController.VERIFY,
                        Map.of("identifier", email, "code", other(resetCode))));
        var resetVerified =
                send(
                        ForgotPasswordController.VERIFY,
                        Map.of("identifier", email, "code", resetCode));
        String resetTicket = json(resetVerified).get("ticket").asString();
        secrets.add(resetTicket);
        problems.add(
                send(
                        ForgotPasswordController.RESET,
                        Map.of("ticket", resetTicket, "newPassword", second)));
        var reset =
                send(
                        ForgotPasswordController.RESET,
                        Map.of("ticket", resetTicket, "newPassword", third));
        assertThat(reset.statusCode()).isEqualTo(204);
        Login afterReset = loginOf(send(LoginController.PASSWORD, passwordBody(phone, third)));
        secrets.addAll(List.of(afterReset.cookie(), afterReset.accessToken()));
        var me = me(afterReset.accessToken());
        assertThat(json(me).get("phoneMasked").asString()).isEqualTo("+91********55");

        // The problem answers: none holds a secret, the number or the email address.
        List<String> searched = new ArrayList<>();
        for (HttpResponse<String> problem : problems) {
            searched.add(problem.body());
        }
        // Redis: every key and value.
        for (String key : redis.keys(TestRedis.PREFIX + "*")) {
            searched.add(key);
            DataType type = redis.type(key);
            switch (type) {
                case STRING -> searched.add(redis.opsForValue().get(key));
                case HASH ->
                        redis.opsForHash()
                                .entries(key)
                                .forEach((field, value) -> searched.add(field + "=" + value));
                case ZSET -> searched.addAll(redis.opsForZSet().range(key, 0, -1));
                default -> searched.add(type.code());
            }
        }
        // The audit log: every column that holds text.
        searched.addAll(
                jdbc.sql(
                                "select type || ' ' || detail::text || ' ' || coalesce(user_agent,"
                                        + " '') from audit_events")
                        .query(String.class)
                        .list());
        // The log of the whole flow.
        searched.add(output.toString());

        List<String> personal = List.of(phone, phone.substring(3), email);
        for (String text : searched) {
            for (String secret : secrets) {
                assertThat(containsAlone(text, secret))
                        .as("a secret in: %s", abbreviate(text))
                        .isFalse();
            }
            for (String data : personal) {
                assertThat(text.toLowerCase()).doesNotContain(data.toLowerCase());
            }
        }
        assertThat(auditTypes())
                .contains(
                        "SIGN_UP",
                        "OTP_SENT",
                        "OTP_FAILED",
                        "LOGIN_FAILED",
                        "LOGIN_SUCCEEDED",
                        "PASSWORD_CHANGED");
    }

    // =========================================================================================
    // Mass assignment
    // =========================================================================================

    @Test
    void extraFieldsCannotMakeAnAdminOrChangeTheAccount() throws Exception {
        String phone = "+919988776644";
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("role", "ADMIN");
        extras.put("status", "DISABLED");
        extras.put("id", "00000000-0000-4000-8000-000000000001");
        extras.put("phoneVerifiedAt", "2020-01-01T00:00:00Z");
        extras.put("emailVerifiedAt", "2020-01-01T00:00:00Z");
        extras.put("passwordHash", "{noop}plain");
        extras.put("failedLoginCount", -5);
        extras.put("lockedUntil", "2099-01-01T00:00:00Z");
        extras.put("createdAt", "2020-01-01T00:00:00Z");

        Map<String, Object> start = new LinkedHashMap<>(startBody(phone, null));
        start.putAll(extras);
        assertThat(send(SignUpController.START, start).statusCode()).isEqualTo(202);
        var verified =
                send(
                        SignUpController.VERIFY,
                        Map.of("phone", phone, "code", sender.lastCode(phone, OtpPurpose.SIGN_UP)));
        Map<String, Object> complete =
                completeBody(json(verified).get("ticket").asString(), phone, null, "First-pass#1");
        complete.putAll(extras);
        var created = send(SignUpController.COMPLETE, complete);
        assertThat(created.statusCode()).isEqualTo(201);

        UserAccount made = users.findByPhone(phone).orElseThrow();
        assertThat(made.getRole()).isEqualTo(UserRole.STUDENT);
        assertThat(made.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(made.getId().toString()).isNotEqualTo(extras.get("id"));
        assertThat(made.getEmailVerifiedAt()).isNull();
        assertThat(made.getPhoneVerifiedAt()).isEqualTo(clock.instant());
        assertThat(made.getCreatedAt()).isEqualTo(clock.instant());
        assertThat(made.getPasswordHash()).startsWith("$argon2id$");
        assertThat(made.getFailedLoginCount()).isZero();
        assertThat(made.getLockedUntil()).isNull();
        String accessToken = json(created).get("accessToken").asString();
        assertThat(claimsOf(accessToken).get("role")).isEqualTo("STUDENT");
        assertThat(json(me(accessToken)).get("role").asString()).isEqualTo("STUDENT");

        // Login and the account addresses ignore them too.
        Map<String, Object> login = new LinkedHashMap<>(passwordBody(phone, "First-pass#1"));
        login.putAll(extras);
        var loggedIn = send(LoginController.PASSWORD, login);
        assertThat(loggedIn.statusCode()).isEqualTo(200);
        String token = json(loggedIn).get("accessToken").asString();
        assertThat(claimsOf(token).get("role")).isEqualTo("STUDENT");

        Map<String, Object> change = new LinkedHashMap<>(extras);
        change.put("currentPassword", "First-pass#1");
        change.put("newPassword", "Second-pass#2");
        change.put("userId", user.getId().toString());
        var changed =
                send(
                        post(AccountController.PASSWORD, change)
                                .header("Authorization", "Bearer " + token));
        assertThat(changed.statusCode()).isEqualTo(204);

        UserAccount after = users.findByPhone(phone).orElseThrow();
        assertThat(after.getRole()).isEqualTo(UserRole.STUDENT);
        assertThat(after.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(hasher.matches("Second-pass#2", after.getPasswordHash())).isTrue();
        // The other account, named in userId, is untouched.
        assertThat(
                        hasher.matches(
                                PASSWORD,
                                users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    // =========================================================================================
    // Helpers
    // =========================================================================================

    private record Login(String cookie, String accessToken) {}

    private record Timed(HttpResponse<String> response, Duration took) {}

    private Login login() throws Exception {
        return login(PASSWORD);
    }

    private Login login(String password) throws Exception {
        return loginOf(send(LoginController.PASSWORD, passwordBody(PHONE, password)));
    }

    private Login loginOf(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 201);
        return new Login(cookie(response), json(response).get("accessToken").asString());
    }

    private HttpResponse<String> refresh(String cookie) throws Exception {
        return send(withCookie(post(AuthController.REFRESH, null), cookie));
    }

    private HttpResponse<String> me(String accessToken) throws Exception {
        return send(
                HttpRequest.newBuilder(uri(MeController.PATH))
                        .header("Authorization", "Bearer " + accessToken)
                        .GET());
    }

    /** What the next login code request answers after one "Forgot password" request. */
    private String nextLoginRequestAfterForgot(String identifier, ThrowingRunnable fill)
            throws Exception {
        return nextLoginRequestAfterForgot(identifier, PHONE, fill);
    }

    /** The same, with the login code asked for {@code loginPhone}. */
    private String nextLoginRequestAfterForgot(
            String identifier, String loginPhone, ThrowingRunnable fill) throws Exception {
        TestRedis.deleteTestKeys(redis);
        fill.run();
        assertThat(
                        send(ForgotPasswordController.REQUEST, Map.of("identifier", identifier))
                                .statusCode())
                .isEqualTo(202);
        var next = send(LoginController.OTP_REQUEST, Map.of("phone", loginPhone));
        return next.statusCode() + " " + withoutRequestId(next);
    }

    /** What the next login code check answers after one "Forgot password" check. */
    private String nextLoginCheckAfterForgotCheck(String identifier) throws Exception {
        TestRedis.deleteTestKeys(redis);
        for (int i = 0; i < 29; i++) {
            rateLimiter.check(
                    "otp-verify-ip-hour",
                    ClientIp.rateLimitSubject(LOCALHOST),
                    30,
                    Duration.ofHours(1));
        }
        assertThat(
                        send(
                                        ForgotPasswordController.VERIFY,
                                        Map.of("identifier", identifier, "code", "000000"))
                                .statusCode())
                .isEqualTo(400);
        var next =
                send(LoginController.OTP_VERIFY, Map.of("phone", UNKNOWN_PHONE, "code", "000000"));
        return next.statusCode() + " " + withoutRequestId(next);
    }

    /** 19 of the 20 code requests per address and hour, as if sent before. */
    private void fillOtpRequestsPerAddress() {
        for (int i = 0; i < 19; i++) {
            rateLimiter.check(
                    "otp-ip-hour", ClientIp.rateLimitSubject(LOCALHOST), 20, Duration.ofHours(1));
        }
    }

    /** 4 of the 5 codes per phone and hour, as if sent before. */
    private void fillOtpRequestsPerPhone(String phone) {
        for (int i = 0; i < 4; i++) {
            rateLimiter.check(
                    List.of(
                            new RateLimit(
                                    "otp-phone-hour", "phone:" + phone, 5, Duration.ofHours(1)),
                            new RateLimit(
                                    "otp-phone-day", "phone:" + phone, 10, Duration.ofDays(1))));
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private Map<String, Object> lockRow() {
        return jdbc.sql("select failed_login_count, locked_until from users where id = :id")
                .param("id", user.getId())
                .query()
                .singleRow();
    }

    private long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }

    private List<String> auditTypes() {
        return jdbc.sql("select type from audit_events order by id").query(String.class).list();
    }

    private static String bodyFor(String address) {
        return address.contains("forgot")
                ? "{\"identifier\":\"" + PHONE + "\",\"code\":\"123456\"}"
                : "{\"phone\":\"" + PHONE + "\",\"code\":\"123456\"}";
    }

    private static Map<String, Object> startBody(String phone, String email) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", NAME);
        body.put("phone", phone);
        body.put("email", email);
        return body;
    }

    private static Map<String, Object> completeBody(
            String ticket, String phone, String email, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ticket", ticket);
        body.put("phone", phone);
        body.put("fullName", NAME);
        body.put("email", email);
        body.put("password", password);
        body.put("acceptedTerms", true);
        return body;
    }

    private static Map<String, Object> passwordBody(String identifier, String password) {
        return Map.of("identifier", identifier, "password", password);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    /** A POST from the website, with a JSON body if one is given. */
    private HttpRequest.Builder post(String path, Object body) {
        return HttpRequest.newBuilder(uri(path))
                .header("Origin", WEBSITE)
                .header("Content-Type", "application/json")
                .header("User-Agent", "attack-scenarios")
                .POST(
                        body == null
                                ? BodyPublishers.noBody()
                                : BodyPublishers.ofString(jsonMapper.writeValueAsString(body)));
    }

    private static HttpRequest.Builder withCookie(HttpRequest.Builder request, String token) {
        return request.header("Cookie", RefreshCookie.NAME + "=" + token);
    }

    private HttpResponse<String> send(String path, Object body) throws Exception {
        return send(post(path, body));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private Timed timed(String path, Object body) throws Exception {
        long started = System.nanoTime();
        HttpResponse<String> response = send(path, body);
        return new Timed(response, Duration.ofNanos(System.nanoTime() - started));
    }

    private static String cookie(HttpResponse<?> response) {
        List<String> cookies = response.headers().allValues("Set-Cookie");
        assertThat(cookies).hasSize(1);
        Matcher matcher = REFRESH_COOKIE.matcher(cookies.getFirst());
        assertThat(matcher.find()).as(cookies.getFirst()).isTrue();
        return matcher.group(1);
    }

    private JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }

    private static String header(HttpResponse<?> response, String name) {
        assertThat(response.headers().allValues(name)).as(name).hasSize(1);
        return response.headers().allValues(name).getFirst();
    }

    private void assertProblem(HttpResponse<String> response, int status, String reason) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        if (reason != null) {
            assertThat(json(response).get("reason").asString()).isEqualTo(reason);
        }
    }

    /**
     * Five wrong tries and the right code afterwards: one answer, word for word, with nothing that
     * counts the tries.
     */
    private void assertAllTheSame(
            List<HttpResponse<String>> wrong,
            HttpResponse<String> rightAfterwards,
            int status,
            String reason) {
        List<HttpResponse<String>> all = new ArrayList<>(wrong);
        all.add(rightAfterwards);
        String first = withoutRequestId(all.getFirst());
        for (HttpResponse<String> answer : all) {
            assertProblem(answer, status, reason);
            assertThat(withoutRequestId(answer)).isEqualTo(first);
            assertThat(json(answer).propertyNames())
                    .containsExactlyInAnyOrder(
                            "title", "status", "detail", "instance", "requestId", "reason");
            assertThat(answer.headers().allValues("Retry-After")).isEmpty();
        }
        assertThat(first.toLowerCase()).doesNotContainPattern("tr(y|ies)|attempt|left|remain");
    }

    /**
     * The same status, body (apart from the request ID) and headers (apart from the request ID and
     * the date). {@code Retry-After} may differ by a second, as the two were counted a moment
     * apart.
     */
    private void assertSameAnswer(
            HttpResponse<String> known, HttpResponse<String> unknown, int status) {
        assertThat(known.statusCode()).as(known.body()).isEqualTo(status);
        assertThat(unknown.statusCode()).as(unknown.body()).isEqualTo(status);
        ObjectNode knownBody = bodyWithoutRequestId(known);
        ObjectNode unknownBody = bodyWithoutRequestId(unknown);
        if (knownBody.has("retryAfter") || unknownBody.has("retryAfter")) {
            assertThat(knownBody.get("retryAfter").asLong())
                    .isCloseTo(unknownBody.get("retryAfter").asLong(), within(1L));
            knownBody.remove("retryAfter");
            unknownBody.remove("retryAfter");
        }
        assertThat(knownBody).isEqualTo(unknownBody);

        Map<String, List<String>> knownHeaders = comparableHeaders(known);
        Map<String, List<String>> unknownHeaders = comparableHeaders(unknown);
        List<String> knownWait = knownHeaders.remove("retry-after");
        List<String> unknownWait = unknownHeaders.remove("retry-after");
        assertThat(knownWait == null).isEqualTo(unknownWait == null);
        if (knownWait != null) {
            assertThat(Long.parseLong(knownWait.getFirst()))
                    .isCloseTo(Long.parseLong(unknownWait.getFirst()), within(1L));
        }
        assertThat(knownHeaders).isEqualTo(unknownHeaders);
    }

    private static void assertAtLeastTheFloor(Timed known, Timed unknown) {
        assertThat(known.took()).isGreaterThanOrEqualTo(FLOOR);
        assertThat(unknown.took()).isGreaterThanOrEqualTo(FLOOR);
    }

    private ObjectNode bodyWithoutRequestId(HttpResponse<String> response) {
        if (response.body().isEmpty()) {
            return jsonMapper.createObjectNode();
        }
        ObjectNode body = (ObjectNode) json(response);
        body.remove("requestId");
        body.remove("instance");
        return body;
    }

    private String withoutRequestId(HttpResponse<String> response) {
        return bodyWithoutRequestId(response).toString();
    }

    private static Map<String, List<String>> comparableHeaders(HttpResponse<?> response) {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        response.headers().map().forEach((name, values) -> headers.put(name.toLowerCase(), values));
        headers.keySet().removeAll(Set.of("x-request-id", "date", "content-length"));
        return headers;
    }

    /** Another 6-digit code than {@code code}. */
    private static String other(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    /**
     * Whether {@code secret} is in {@code text}. A 6-digit code counts only where it stands alone,
     * not inside a longer number such as a time stamp in the log.
     */
    private static boolean containsAlone(String text, String secret) {
        if (secret.chars().allMatch(Character::isDigit)) {
            return Pattern.compile("(?<![0-9])" + secret + "(?![0-9])").matcher(text).find();
        }
        return text.contains(secret);
    }

    private static String abbreviate(String text) {
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    // --- JWTs ------------------------------------------------------------------------------

    private Map<String, Object> claimsOf(String token) {
        String payload = token.split("\\.")[1];
        byte[] json = Base64.getUrlDecoder().decode(payload);
        @SuppressWarnings("unchecked")
        Map<String, Object> claims =
                jsonMapper.readValue(new String(json, StandardCharsets.UTF_8), LinkedHashMap.class);
        return claims;
    }

    private static Map<String, Object> with(Map<String, Object> claims, Object... changes) {
        Map<String, Object> changed = new LinkedHashMap<>(claims);
        for (int i = 0; i < changes.length; i += 2) {
            changed.put((String) changes[i], changes[i + 1]);
        }
        return changed;
    }

    private String sign(byte[] key, JWSAlgorithm algorithm, String type, Map<String, Object> claims)
            throws Exception {
        JWSHeader header =
                new JWSHeader.Builder(algorithm)
                        .type(new JOSEObjectType(type))
                        .keyID(jwtKeys.current().getKeyID())
                        .build();
        JWSObject jws = new JWSObject(header, new Payload(claims));
        jws.sign(new MACSigner(key));
        return jws.serialize();
    }

    private String unsigned(Map<String, Object> claims) {
        String header = "{\"alg\":\"none\",\"typ\":\"at+jwt\"}";
        return base64(header) + "." + base64(jsonMapper.writeValueAsString(claims)) + ".";
    }

    /** The token with another payload and its old signature. */
    private String withPayload(String token, Map<String, Object> claims) {
        String[] parts = token.split("\\.");
        return parts[0] + "." + base64(jsonMapper.writeValueAsString(claims)) + "." + parts[2];
    }

    private static String base64(String text) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
