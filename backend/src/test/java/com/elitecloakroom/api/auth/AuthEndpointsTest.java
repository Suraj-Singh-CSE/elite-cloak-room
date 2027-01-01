package com.elitecloakroom.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Refresh, logout and access tokens over real HTTP, with the settings of production. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com,https://example.com")
@Import({TestClockConfiguration.class, AuthEndpointsTest.TestController.class})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class AuthEndpointsTest {

    private static final String WEBSITE = "https://www.example.com";
    private static final String ME = "/api/v1/test/me";
    private static final String ADMIN_ONLY = "/api/v1/test/admin";

    /** The exact cookie, apart from the token and the date in {@code Expires}. */
    private static final Pattern SET_COOKIE =
            Pattern.compile(
                    "__Secure-ecr_refresh=([A-Za-z0-9_-]{43}); Path=/api/v1/auth;"
                            + " Max-Age=(\\d+); Expires=[^;]+ GMT; Secure; HttpOnly;"
                            + " SameSite=Strict");

    private static final String CLEAR_COOKIE =
            "__Secure-ecr_refresh=; Path=/api/v1/auth; Max-Age=0;"
                    + " Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure; HttpOnly; SameSite=Strict";

    /** Exists only in tests: addresses that need an access token. */
    @RestController
    static class TestController {

        @GetMapping(ME)
        AuthenticatedUser me(@AuthenticationPrincipal AuthenticatedUser user) {
            return user;
        }

        @GetMapping(ADMIN_ONLY)
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "ok";
        }
    }

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> secrets = new ArrayList<>();

    @LocalServerPort private int port;
    @Autowired private SessionService sessions;
    @Autowired private LoginSessionRepository sessionRows;
    @Autowired private UserAccountRepository users;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private Environment environment;

    private UserAccount user;

    @BeforeEach
    void createUser() {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
        user = users.save(new UserAccount("Asha Kumar", "+919876543210", clock.instant()));
        secrets.clear();
        secrets.add(environment.getProperty("JWT_SECRET"));
    }

    @Test
    void refreshSwapsTheCookieForANewAccessToken() throws Exception {
        IssuedTokens login = login();

        var response = send(refresh(login.refreshToken()).header("Origin", WEBSITE));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(header(response, "Content-Type")).startsWith("application/json");
        assertThat(header(response, "Cache-Control")).contains("no-store");
        assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
        assertThat(header(response, "Access-Control-Allow-Credentials")).isEqualTo("true");

        Matcher cookie = SET_COOKIE.matcher(header(response, "Set-Cookie"));
        assertThat(cookie.matches()).as(header(response, "Set-Cookie")).isTrue();
        String newToken = cookie.group(1);
        secrets.add(newToken);
        assertThat(newToken).isNotEqualTo(login.refreshToken());
        assertThat(Long.parseLong(cookie.group(2))).isEqualTo(Duration.ofDays(30).toSeconds());

        JsonNode body = jsonMapper.readTree(response.body());
        assertThat(body.propertyNames()).containsExactlyInAnyOrder("accessToken", "expiresIn");
        assertThat(body.get("expiresIn").asLong()).isEqualTo(900);
        assertThat(response.body()).doesNotContain(newToken, login.refreshToken());
        String accessToken = body.get("accessToken").asString();
        secrets.add(accessToken);

        var me = send(request(ME).header("Authorization", "Bearer " + accessToken));
        assertThat(me.statusCode()).isEqualTo(200);
        JsonNode principal = jsonMapper.readTree(me.body());
        assertThat(principal.get("id").asString()).isEqualTo(user.getId().toString());
        assertThat(principal.get("role").asString()).isEqualTo("STUDENT");
        LoginSession current =
                sessionRows.findByTokenHash(RefreshTokens.hash(newToken)).orElseThrow();
        assertThat(principal.get("sessionId").asString()).isEqualTo(current.getId().toString());

        // The Max-Age counts down to the end of the login.
        clock.advance(Duration.ofDays(10));
        var later = send(refresh(newToken).header("Origin", WEBSITE));
        Matcher laterCookie = SET_COOKIE.matcher(header(later, "Set-Cookie"));
        assertThat(laterCookie.matches()).isTrue();
        secrets.add(laterCookie.group(1));
        assertThat(Long.parseLong(laterCookie.group(2))).isEqualTo(Duration.ofDays(20).toSeconds());
    }

    @Test
    void theOtherAddressOfTheWebsiteMayRefreshToo() throws Exception {
        var response =
                send(refresh(login().refreshToken()).header("Origin", "https://example.com"));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(header(response, "Access-Control-Allow-Origin"))
                .isEqualTo("https://example.com");
    }

    @Test
    void aReusedCookieEndsTheLogin() throws Exception {
        IssuedTokens login = login();
        var first = send(refresh(login.refreshToken()).header("Origin", WEBSITE));
        Matcher cookie = SET_COOKIE.matcher(header(first, "Set-Cookie"));
        assertThat(cookie.matches()).isTrue();
        secrets.add(cookie.group(1));
        clock.advance(Duration.ofMinutes(1));

        var reused = send(refresh(login.refreshToken()).header("Origin", WEBSITE));
        assertProblem(reused, 401);
        assertThat(reused.headers().firstValue("Set-Cookie")).isEmpty();
        assertProblem(send(refresh(cookie.group(1)).header("Origin", WEBSITE)), 401);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "https://evil.example",
                "http://www.example.com",
                "https://www.example.com:8443",
                "https://www.example.com.evil.example",
                "null",
                "SELF"
            })
    void refreshAndLogoutFromAnotherWebsiteAreRefused(String origin, CapturedOutput output)
            throws Exception {
        IssuedTokens login = login();
        String sent = origin.equals("SELF") ? "http://127.0.0.1:" + port : origin;

        for (String path : new String[] {AuthController.REFRESH, AuthController.LOGOUT}) {
            HttpRequest.Builder request = withCookie(post(path), login.refreshToken());
            if (!sent.isEmpty()) {
                request.header("Origin", sent);
            }
            var response = send(request);
            assertProblem(response, 403);
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
            assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
        }
        LoginSession session = sessionRows.findById(login.sessionId()).orElseThrow();
        assertThat(session.getRevokedAt()).as("neither rotated nor logged out").isNull();
        assertNoSecretIn(output);
    }

    @Test
    void twoOriginHeadersAreRefused() throws Exception {
        var response =
                send(
                        refresh(login().refreshToken())
                                .header("Origin", WEBSITE)
                                .header("Origin", "https://evil.example"));
        assertProblem(response, 403);
    }

    @Test
    void theWebsiteMayAskBeforeSendingTheCookie() throws Exception {
        var preflight = send(preflight(AuthController.REFRESH, WEBSITE));
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(header(preflight, "Access-Control-Allow-Origin")).isEqualTo(WEBSITE);
        assertThat(header(preflight, "Access-Control-Allow-Credentials")).isEqualTo("true");
        assertThat(header(preflight, "Access-Control-Allow-Methods")).isEqualTo("POST");

        assertProblem(send(preflight(AuthController.LOGOUT, "https://evil.example")), 403);

        var elsewhere = send(preflight("/api/v1/health", WEBSITE));
        assertThat(elsewhere.statusCode()).isEqualTo(200);
        assertThat(elsewhere.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
    }

    @Test
    void refreshWithoutAGoodCookieIsRefused(CapturedOutput output) throws Exception {
        IssuedTokens login = login();
        List<HttpRequest.Builder> requests =
                List.of(
                        post(AuthController.REFRESH),
                        withCookie(post(AuthController.REFRESH), "nonsense"),
                        withCookie(post(AuthController.REFRESH), RefreshTokens.generate()),
                        post(AuthController.REFRESH)
                                .header(
                                        "Cookie",
                                        RefreshCookie.NAME
                                                + "="
                                                + login.refreshToken()
                                                + "; "
                                                + RefreshCookie.NAME
                                                + "="
                                                + RefreshTokens.generate()),
                        post(AuthController.REFRESH)
                                .header("Cookie", "ecr_refresh=" + login.refreshToken()));
        for (HttpRequest.Builder request : requests) {
            var response = send(request.header("Origin", WEBSITE));
            assertProblem(response, 401);
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
            assertThat(response.body()).doesNotContain(login.refreshToken());
        }
        assertThat(sessionRows.findById(login.sessionId()).orElseThrow().getRevokedAt()).isNull();
        assertNoSecretIn(output);
    }

    @Test
    void theOriginMustBeExactlyTheSame() throws Exception {
        // Spring's CORS check ignores case, so this one is refused only by the origin check.
        assertProblem(
                send(refresh(login().refreshToken()).header("Origin", "https://WWW.EXAMPLE.COM")),
                403);
    }

    @Test
    void onlyPostIsOpen() throws Exception {
        IssuedTokens login = login();
        assertProblem(
                send(
                        withCookie(request(AuthController.REFRESH), login.refreshToken())
                                .header("Origin", WEBSITE)),
                403);
        assertProblem(send(withCookie(request(AuthController.REFRESH), login.refreshToken())), 403);
        assertProblem(send(post("/api/v1/auth/other").header("Origin", WEBSITE)), 401);
        assertThat(sessionRows.findById(login.sessionId()).orElseThrow().getRevokedAt()).isNull();
    }

    @Test
    void anAccessTokenSentToRefreshIsIgnored() throws Exception {
        var response =
                send(
                        refresh(login().refreshToken())
                                .header("Origin", WEBSITE)
                                .header("Authorization", "Bearer expired.or.invalid"));
        assertThat(response.statusCode()).isEqualTo(200);
    }

    @Test
    void logoutEndsTheSessionAndDeletesTheCookie(CapturedOutput output) throws Exception {
        IssuedTokens login = login();

        var response =
                send(
                        withCookie(post(AuthController.LOGOUT), login.refreshToken())
                                .header("Origin", WEBSITE));
        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
        assertThat(header(response, "Set-Cookie")).isEqualTo(CLEAR_COOKIE);
        assertThat(header(response, "Access-Control-Allow-Credentials")).isEqualTo("true");
        assertThat(sessionRows.findById(login.sessionId()).orElseThrow().getRevokeReason())
                .isEqualTo(RevokeReason.LOGOUT);

        assertProblem(send(refresh(login.refreshToken()).header("Origin", WEBSITE)), 401);

        for (HttpRequest.Builder again :
                List.of(
                        withCookie(post(AuthController.LOGOUT), login.refreshToken()),
                        post(AuthController.LOGOUT),
                        withCookie(post(AuthController.LOGOUT), "nonsense"))) {
            var repeated = send(again.header("Origin", WEBSITE));
            assertThat(repeated.statusCode()).isEqualTo(204);
            assertThat(header(repeated, "Set-Cookie")).isEqualTo(CLEAR_COOKIE);
        }
        assertNoSecretIn(output);
    }

    @Test
    void theApiNeedsAValidAccessToken() throws Exception {
        IssuedTokens login = login();
        String token = login.accessToken().value();

        assertThat(send(request(ME).header("Authorization", "Bearer " + token)).statusCode())
                .isEqualTo(200);

        var missing = send(request(ME));
        assertProblem(missing, 401);
        assertThat(header(missing, "WWW-Authenticate")).isEqualTo("Bearer");
        assertProblem(send(request(ME).header("Authorization", "Bearer nonsense")), 401);
        assertProblem(send(request(ME).header("Authorization", "Bearer " + token + "x")), 401);
        assertProblem(send(request(ME).header("Authorization", "Basic " + token)), 401);
        assertProblem(send(request(ME + "?access_token=" + token)), 401);
        assertProblem(send(withCookie(request(ME), login.refreshToken())), 401);

        clock.advance(Duration.ofMinutes(15).plusSeconds(31));
        var expired = send(request(ME).header("Authorization", "Bearer " + token));
        assertProblem(expired, 401);
        assertThat(expired.body()).doesNotContain(token).doesNotContainIgnoringCase("expired");
    }

    @Test
    void rolesComeFromTheAccessToken() throws Exception {
        String token = login().accessToken().value();
        assertProblem(send(request(ADMIN_ONLY).header("Authorization", "Bearer " + token)), 403);
    }

    @Test
    void secretsNeverReachTheLog(CapturedOutput output) throws Exception {
        IssuedTokens login = login();
        var first = send(refresh(login.refreshToken()).header("Origin", WEBSITE));
        Matcher cookie = SET_COOKIE.matcher(header(first, "Set-Cookie"));
        assertThat(cookie.matches()).isTrue();
        secrets.add(cookie.group(1));
        secrets.add(jsonMapper.readTree(first.body()).get("accessToken").asString());
        clock.advance(Duration.ofMinutes(1));
        send(refresh(login.refreshToken()).header("Origin", WEBSITE)); // reuse: logged as a warning
        send(refresh(cookie.group(1)).header("Origin", WEBSITE));
        send(withCookie(post(AuthController.LOGOUT), cookie.group(1)).header("Origin", WEBSITE));

        assertThat(output).contains("Refresh refused: REUSED");
        assertNoSecretIn(output);
    }

    private IssuedTokens login() {
        IssuedTokens tokens = sessions.create(user, "Mozilla/5.0 (test)", null);
        secrets.add(tokens.refreshToken());
        secrets.add(tokens.accessToken().value());
        return tokens;
    }

    private void assertNoSecretIn(CapturedOutput output) {
        assertThat(secrets).isNotEmpty().allSatisfy(secret -> assertThat(secret).isNotBlank());
        for (String secret : secrets) {
            assertThat(output.toString()).doesNotContain(secret);
        }
        assertThat(output.toString()).doesNotContain(RefreshCookie.NAME + "=");
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private HttpRequest.Builder post(String path) {
        return request(path).POST(BodyPublishers.noBody());
    }

    private HttpRequest.Builder refresh(String token) {
        return withCookie(post(AuthController.REFRESH), token);
    }

    private static HttpRequest.Builder withCookie(HttpRequest.Builder request, String token) {
        return request.header("Cookie", RefreshCookie.NAME + "=" + token);
    }

    private HttpRequest.Builder preflight(String path, String origin) {
        return request(path)
                .method("OPTIONS", BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST");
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
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        assertThat(response.body())
                .contains("\"status\":" + status)
                .contains("\"requestId\":\"" + header(response, "X-Request-Id") + "\"");
        for (String secret : secrets) {
            assertThat(response.body()).doesNotContain(secret);
        }
    }
}
