package com.elitecloakroom.api.otp;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.account.ForgotPasswordController;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.environment.Deployment;
import com.elitecloakroom.api.login.LoginController;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.signup.SignUpController;
import com.elitecloakroom.api.user.PhoneNumber;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A staging server with test numbers, over real HTTP with PostgreSQL and Redis, as the Render
 * Blueprint sets it up: the codes of other numbers go to the log, and a test number signs up, logs
 * in with a code and resets its password with 000000, without any code in the log.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "app.environment=staging",
            "app.otp.sender=log",
            "app.otp.allow-log-sender=true",
            "app.otp.test-numbers=+919000000001,+919000000002",
            "WEB_ORIGIN=https://www.example.com"
        })
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class OtpTestNumbersEndToEndTest {

    private static final String WEBSITE = "https://www.example.com";
    private static final String TEST_PHONE = "9000000001";
    private static final String PASSWORD = "Luggage#2027";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort private int port;
    @Autowired private Deployment deployment;
    @Autowired private OtpProperties properties;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void clean() {
        TestDatabase.deleteAllRows(jdbc);
        TestRedis.deleteTestKeys(redis);
    }

    @Test
    void readsTheTestNumbersAsTheEnvironmentGivesThem() {
        assertThat(deployment.otpTestNumbers())
                .containsExactly(
                        PhoneNumber.parse("+919000000001"), PhoneNumber.parse("+919000000002"));
        assertThat(properties.testNumbers()).containsExactly("+919000000001", "+919000000002");
    }

    @Test
    void aTestNumberSignsUpLogsInAndResetsItsPasswordWith000000(CapturedOutput output)
            throws Exception {
        // Sign-up: start, verify with 000000, complete.
        var started =
                send(SignUpController.START, body("fullName", "Test One", "phone", TEST_PHONE));
        assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
        assertThat(json(started).get("codeSentTo").asString()).isEqualTo("+91********01");
        assertThat(json(started).get("resendAfter").asLong()).isEqualTo(30);
        assertThat(json(started).get("validFor").asLong()).isEqualTo(300);

        var wrong = send(SignUpController.VERIFY, body("phone", TEST_PHONE, "code", "123456"));
        assertThat(wrong.statusCode()).as(wrong.body()).isEqualTo(400);

        var verified = send(SignUpController.VERIFY, body("phone", TEST_PHONE, "code", "000000"));
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        String ticket = json(verified).get("ticket").asString();

        var completed =
                send(
                        SignUpController.COMPLETE,
                        body(
                                "ticket",
                                ticket,
                                "phone",
                                TEST_PHONE,
                                "fullName",
                                "Test One",
                                "password",
                                PASSWORD,
                                "acceptedTerms",
                                true,
                                "whatsappUpdates",
                                false));
        assertThat(completed.statusCode()).as(completed.body()).isEqualTo(201);

        // Login with a code.
        var requested = send(LoginController.OTP_REQUEST, body("phone", TEST_PHONE));
        assertThat(requested.statusCode()).as(requested.body()).isEqualTo(202);
        var loggedIn =
                send(LoginController.OTP_VERIFY, body("phone", TEST_PHONE, "code", "000000"));
        assertThat(loggedIn.statusCode()).as(loggedIn.body()).isEqualTo(200);
        assertThat(json(loggedIn).get("accessToken").asString()).isNotBlank();

        // "Forgot password".
        var asked = send(ForgotPasswordController.REQUEST, body("identifier", TEST_PHONE));
        assertThat(asked.statusCode()).as(asked.body()).isEqualTo(202);
        var checked =
                send(
                        ForgotPasswordController.VERIFY,
                        body("identifier", TEST_PHONE, "code", "000000"));
        assertThat(checked.statusCode()).as(checked.body()).isEqualTo(200);
        var reset =
                send(
                        ForgotPasswordController.RESET,
                        body(
                                "ticket",
                                json(checked).get("ticket").asString(),
                                "newPassword",
                                "Suitcase#2028"));
        assertThat(reset.statusCode()).as(reset.body()).isEqualTo(204);

        // Nothing was "sent": no code in the log.
        assertThat(output.getAll()).doesNotContain("Development OTP");
        // The audit log tells the rows of a test number apart.
        List<String> otpRows =
                jdbc.sql(
                                "select type || ' ' || detail::text from audit_events where type"
                                        + " in ('OTP_SENT', 'OTP_FAILED') order by id")
                        .query(String.class)
                        .list();
        assertThat(otpRows)
                .hasSize(4)
                .allMatch(row -> row.contains("\"testNumber\": true"))
                .anyMatch(row -> row.contains("\"purpose\": \"SIGN_UP\""))
                .anyMatch(row -> row.contains("\"purpose\": \"LOGIN\""))
                .anyMatch(row -> row.contains("\"purpose\": \"RESET_PASSWORD\""));
    }

    @Test
    void otherNumbersStillGetARandomCodeInTheLog(CapturedOutput output) throws Exception {
        var started =
                send(
                        SignUpController.START,
                        body("fullName", "Rahul Sharma", "phone", "9876543210"));
        assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
        assertThat(output.getAll()).contains("Development OTP for +91********10 (SIGN_UP)");
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private HttpResponse<String> send(String path, Map<String, Object> body) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .header("Origin", WEBSITE)
                        .header("User-Agent", "Mozilla/5.0 (test numbers)")
                        .POST(BodyPublishers.ofString(jsonMapper.writeValueAsString(body)))
                        .build();
        return client.send(request, BodyHandlers.ofString());
    }

    private JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }
}
