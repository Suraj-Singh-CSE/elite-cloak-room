package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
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
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.annotation.DirtiesContext;

/** Sends real requests to the real server, with the settings of production. */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "WEB_ORIGIN=https://www.example.com")
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class ApiSecurityTest {

    private static final String HEALTH = "/api/v1/health";
    private static final String UUID = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort private int port;

    @Test
    void healthIsPublic() throws Exception {
        var response = send(request(HEALTH));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
        assertThat(send(request(HEALTH).HEAD()).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/unknown",
                "/error",
                "/login",
                "/logout",
                "/actuator",
                "/actuator/health",
                "/api/docs",
                "/api/openapi",
                "/api/swagger-ui/index.html",
                "/swagger-ui/index.html",
                "/webjars/swagger-ui/index.html",
                "/v3/api-docs",
                "/settings.json",
                HEALTH + "/",
                HEALTH + "/more"
            })
    void everythingElseIsClosed(String path) throws Exception {
        var response = send(request(path));
        assertProblem(response, 401);
        assertThat(header(response, "WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void healthCannotBeChanged() throws Exception {
        assertProblem(send(request(HEALTH).POST(BodyPublishers.ofString("{}"))), 401);
    }

    @ParameterizedTest
    @ValueSource(strings = {HEALTH, "/unknown", "/odd;path"})
    void everyAnswerHasSecurityHeaders(String path) throws Exception {
        var response = send(request(path));
        assertThat(header(response, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(header(response, "X-Frame-Options")).isEqualTo("DENY");
        assertThat(header(response, "Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(header(response, "Content-Security-Policy"))
                .contains("default-src 'none'", "frame-ancestors 'none'")
                .doesNotContain("self");
        assertThat(header(response, "Cache-Control")).contains("no-store");
        assertThat(header(response, "Strict-Transport-Security")).isEqualTo("max-age=31536000");
        assertThat(response.headers().map()).doesNotContainKeys("server", "x-powered-by");
    }

    @Test
    void websiteMayCallTheApi() throws Exception {
        var preflight = send(preflight("https://www.example.com"));
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(header(preflight, "Access-Control-Allow-Origin"))
                .isEqualTo("https://www.example.com");
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();

        var response = send(request(HEALTH).header("Origin", "https://www.example.com"));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(header(response, "Access-Control-Allow-Origin"))
                .isEqualTo("https://www.example.com");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://evil.example",
                "http://www.example.com",
                "https://www.example.com.evil.example",
                "null"
            })
    void otherWebsitesMayNot(String origin) throws Exception {
        for (var request :
                new HttpRequest.Builder[] {
                    preflight(origin), request(HEALTH).header("Origin", origin)
                }) {
            var response = send(request);
            assertProblem(response, 403);
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        }
    }

    @Test
    void requestIdOfTheClientIsIgnored() throws Exception {
        String sent = "11111111-1111-1111-1111-111111111111";
        var response = send(request(HEALTH).header("X-Request-Id", sent));
        assertThat(header(response, "X-Request-Id")).matches(UUID).isNotEqualTo(sent);
        assertThat(header(send(request(HEALTH)), "X-Request-Id"))
                .isNotEqualTo(header(response, "X-Request-Id"));
    }

    @Test
    void oversizedBodyIsRefused() throws Exception {
        String large = "a".repeat(64 * 1024 + 1);
        assertProblem(send(request("/unknown").POST(BodyPublishers.ofString(large))), 413);
    }

    /** These errors come from Tomcat, before Spring sees the request. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "GET /a|<b> HTTP/1.1\r\nHost: x\r\n\r\n",
                "GET /%zz HTTP/1.1\r\nHost: x\r\n\r\n",
                "GET / HTTP/1.1\r\n\r\n",
                "TRACE / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n",
                "LARGE HEADER"
            })
    void errorsOfTheServerHaveTheSameFormat(String request) throws Exception {
        String text =
                request.equals("LARGE HEADER")
                        ? "GET / HTTP/1.1\r\nHost: x\r\nX-Large: " + "a".repeat(9000) + "\r\n\r\n"
                        : request;
        assertThat(sendRaw(text))
                .containsPattern("^HTTP/1.1 (400|405) ")
                .contains("Content-Type: application/problem+json")
                .contains("X-Content-Type-Options: nosniff")
                .containsPattern("\"requestId\":\"" + UUID + "\"")
                .doesNotContain("Tomcat", "<html", "xception");
    }

    @Test
    void noUserIsGenerated(@Autowired ApplicationContext context, CapturedOutput output) {
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
        assertThat(output.toString()).doesNotContainIgnoringCase("password");
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private HttpRequest.Builder preflight(String origin) {
        return request(HEALTH)
                .method("OPTIONS", BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization, content-type");
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private String sendRaw(String request) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Also checks that the header is there only once. */
    private static String header(HttpResponse<?> response, String name) {
        assertThat(response.headers().allValues(name)).as(name).hasSize(1);
        return response.headers().allValues(name).getFirst();
    }

    private static void assertProblem(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        assertThat(response.body())
                .contains("\"status\":" + status)
                .contains("\"requestId\":\"" + header(response, "X-Request-Id") + "\"");
    }
}
