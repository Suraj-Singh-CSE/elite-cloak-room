package com.elitecloakroom.api.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.LoginSession;
import com.elitecloakroom.api.auth.LoginSessionRepository;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

/** Changing the password while logged in (D17), over real HTTP. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com")
@Import(TestClockConfiguration.class)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class ChangePasswordTest {

    private static final String PHONE = "+919876543210";
    private static final String OLD = "Old-pass-1";
    private static final String NEW = "New-pass-2";

    @LocalServerPort private int port;
    @Autowired private UserAccountRepository users;
    @Autowired private SessionService sessions;
    @Autowired private LoginSessionRepository sessionRows;
    @Autowired private PasswordHasher hasher;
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
        http = new Http(port, jsonMapper);
        user = new UserAccount("Asha Kumar", PHONE, clock.instant());
        user.changePasswordHash(hasher.hash(OLD), clock.instant());
        user = users.save(user);
        secrets.clear();
        secrets.addAll(List.of(OLD, NEW));
        Mockito.reset(alerts);
    }

    @Test
    void changesThePasswordAndEndsEveryOtherLogin(CapturedOutput output) throws Exception {
        IssuedTokens here = login();
        IssuedTokens otherDevice = login();
        // The session of this device was rotated since its access token was issued: the login
        // stays all the same.
        IssuedTokens rotated = sessions.rotate(here.refreshToken(), "test", null);
        remember(rotated);
        setLoginFailures(3, clock.instant().plus(Duration.ofMinutes(10)));
        clock.advance(Duration.ofMinutes(1));

        var response = http.send(change(here.accessToken().value(), OLD, NEW));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
        assertThat(response.body()).isEmpty();

        UserAccount stored = users.findById(user.getId()).orElseThrow();
        assertThat(hasher.matches(NEW, stored.getPasswordHash())).isTrue();
        assertThat(hasher.matches(OLD, stored.getPasswordHash())).isFalse();
        assertThat(stored.getPasswordChangedAt()).isEqualTo(clock.instant());
        assertThat(stored.getFailedLoginCount()).isZero();
        assertThat(stored.getLockedUntil()).isNull();

        LoginSession other = session(otherDevice);
        assertThat(other.getRevokedAt()).isNotNull();
        assertThat(other.getRevokeReason()).isEqualTo(RevokeReason.PASSWORD_CHANGED);
        assertThat(session(rotated).getRevokedAt()).isNull();

        // This device still refreshes; the other one does not.
        assertThat(http.send(refresh(rotated.refreshToken())).statusCode()).isEqualTo(200);
        assertThat(http.send(refresh(otherDevice.refreshToken())).statusCode()).isEqualTo(401);

        List<Map<String, Object>> audit =
                jdbc.sql(
                                "select type, detail::text as detail from audit_events"
                                        + " where type in ('PASSWORD_CHANGED', 'SESSION_REVOKED')"
                                        + " order by id")
                        .query()
                        .listOfRows();
        assertThat(audit)
                .extracting(row -> row.get("type"))
                .containsExactly("SESSION_REVOKED", "PASSWORD_CHANGED");
        JsonNode detail = jsonMapper.readTree((String) audit.get(1).get("detail"));
        assertThat(detail.get("method").asString()).isEqualTo("change");
        assertThat(detail.get("sessionsEnded").asInt()).isEqualTo(1);
        assertThat(detail.get("sessionId").asString()).isEqualTo(here.sessionId().toString());

        Mockito.verify(alerts).passwordChanged(user.getId(), SecurityAlerts.PasswordChange.CHANGED);
        assertNoSecretIn(output, audit.toString());
    }

    @Test
    void aWrongCurrentPasswordChangesNothingAndIsLimited(CapturedOutput output) throws Exception {
        IssuedTokens here = login();
        IssuedTokens other = login();
        String before = users.findById(user.getId()).orElseThrow().getPasswordHash();

        for (int attempt = 0; attempt < 5; attempt++) {
            var wrong = http.send(change(here.accessToken().value(), "Wrong-pass-9", NEW));
            JsonNode body = http.assertProblem(wrong, 400, "current-password-wrong", secrets);
            assertThat(body.get("detail").asString()).isEqualTo("The current password is wrong.");
        }
        // The sixth attempt is refused before the password is looked at, even the right one.
        var limited = http.send(change(here.accessToken().value(), OLD, NEW));
        http.assertProblem(limited, 429, "too-many-attempts", secrets);
        long retryAfter = Long.parseLong(Http.header(limited, "Retry-After"));
        assertThat(retryAfter).isBetween(1L, Duration.ofMinutes(15).toSeconds());

        assertThat(users.findById(user.getId()).orElseThrow().getPasswordHash()).isEqualTo(before);
        assertThat(session(other).getRevokedAt()).isNull();
        assertThat(
                        jdbc.sql(
                                        "select count(*) from audit_events where type = 'PASSWORD_CHANGED'")
                                .query(Long.class)
                                .single())
                .isZero();
        Mockito.verifyNoInteractions(alerts);
        assertNoSecretIn(output, "");
    }

    @Test
    void anAccountWithoutAPasswordIsSentToForgotPassword() throws Exception {
        UserAccount otpOnly =
                users.save(new UserAccount("Ravi Das", "+919123456780", clock.instant()));
        IssuedTokens login = remember(sessions.create(otpOnly, "test", null));

        var response = http.send(change(login.accessToken().value(), "anything", NEW));

        JsonNode body = http.assertProblem(response, 409, "no-password", secrets);
        assertThat(body.get("detail").asString())
                .isEqualTo("This account has no password yet. Use Forgot password to set one.");
        assertThat(users.findById(otpOnly.getId()).orElseThrow().hasPassword()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "short-1, too-short, LENGTH",
        "no-number-here, no-number, NUMBER_AND_SYMBOL",
        "NoSymbol123, no-symbol, NUMBER_AND_SYMBOL",
        "Old-pass-1, same-as-old, NOT_OLD",
        "+91 98765-43210!, same-as-phone, NOT_PHONE"
    })
    void eachRuleOfTheDesignIsReported(String password, String problem, String rule)
            throws Exception {
        IssuedTokens login = login();
        String before = users.findById(user.getId()).orElseThrow().getPasswordHash();

        var response = http.send(change(login.accessToken().value(), OLD, password));

        JsonNode body = http.assertProblem(response, 422, "password-rules", List.of(password));
        assertThat(body.get("problems")).hasSize(1);
        JsonNode first = body.get("problems").get(0);
        assertThat(first.get("reason").asString()).isEqualTo(problem);
        assertThat(first.get("rule").asString()).isEqualTo(rule);
        assertThat(first.get("message").asString()).startsWith("Password ");
        assertThat(users.findById(user.getId()).orElseThrow().getPasswordHash()).isEqualTo(before);
    }

    @Test
    void severalBrokenRulesAreAllReported() throws Exception {
        var response = http.send(change(login().accessToken().value(), OLD, "abc"));
        JsonNode body = http.assertProblem(response, 422, "password-rules", secrets);
        List<String> codes = new ArrayList<>();
        body.get("problems").forEach(problem -> codes.add(problem.get("reason").asString()));
        assertThat(codes).containsExactly("too-short", "no-number", "no-symbol");
    }

    @Test
    void needsAnAccessToken() throws Exception {
        var none = http.send(http.post(AccountController.PASSWORD, body(OLD, NEW)));
        http.assertProblem(none, 401, null, secrets);
        assertThat(Http.header(none, "WWW-Authenticate")).startsWith("Bearer");

        var bad = http.send(change("not-a-token", OLD, NEW));
        http.assertProblem(bad, 401, null, secrets);
        assertThat(
                        hasher.matches(
                                OLD, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    @Test
    void anAccessTokenOfAnEndedLoginCannotChangeThePassword() throws Exception {
        IssuedTokens login = login();
        sessions.logout(login.refreshToken(), "test", null);

        var response = http.send(change(login.accessToken().value(), OLD, NEW));

        http.assertProblem(response, 401, "login-ended", secrets);
        assertThat(
                        hasher.matches(
                                OLD, users.findById(user.getId()).orElseThrow().getPasswordHash()))
                .isTrue();
    }

    @Test
    void aLockedOrDisabledAccountCannotChangeThePassword() throws Exception {
        IssuedTokens login = login();
        UserAccount stored = users.findById(user.getId()).orElseThrow();
        stored.changeStatus(UserStatus.DISABLED, clock.instant());
        users.save(stored);

        var response = http.send(change(login.accessToken().value(), OLD, NEW));

        http.assertProblem(response, 403, "account-not-active", secrets);
    }

    @Test
    void aBodyWithoutTheFieldsIsRefused() throws Exception {
        var response =
                http.send(
                        http.post(AccountController.PASSWORD, Map.of("newPassword", NEW))
                                .header(
                                        "Authorization",
                                        "Bearer " + login().accessToken().value()));
        http.assertProblem(response, 400, null, secrets);
    }

    private IssuedTokens login() {
        return remember(sessions.create(users.findById(user.getId()).orElseThrow(), "test", null));
    }

    private IssuedTokens remember(IssuedTokens tokens) {
        secrets.add(tokens.refreshToken());
        secrets.add(tokens.accessToken().value());
        return tokens;
    }

    private LoginSession session(IssuedTokens tokens) {
        return sessionRows.findById(tokens.sessionId()).orElseThrow();
    }

    private void setLoginFailures(int count, java.time.Instant lockedUntil) {
        jdbc.sql(
                        "update users set failed_login_count = :count, locked_until = :until where id = :id")
                .param("count", count)
                .param("until", java.sql.Timestamp.from(lockedUntil))
                .param("id", user.getId())
                .update();
    }

    private static Map<String, String> body(String current, String next) {
        return Map.of("currentPassword", current, "newPassword", next);
    }

    private HttpRequest.Builder change(String accessToken, String current, String next) {
        return http.post(AccountController.PASSWORD, body(current, next))
                .header("Authorization", "Bearer " + accessToken);
    }

    private HttpRequest.Builder refresh(String refreshToken) {
        return HttpRequest.newBuilder(
                        java.net.URI.create("http://127.0.0.1:" + port + AuthController.REFRESH))
                .header("Origin", Http.WEBSITE)
                .header("Cookie", RefreshCookie.NAME + "=" + refreshToken)
                .POST(BodyPublishers.noBody());
    }

    private void assertNoSecretIn(CapturedOutput output, String audit) {
        String log = output.toString();
        for (String secret : secrets) {
            assertThat(log).doesNotContain(secret);
            assertThat(audit).doesNotContain(secret);
        }
        assertThat(log).doesNotContain("$argon2id$");
        assertThat(audit).doesNotContain("$argon2id$");
    }
}
