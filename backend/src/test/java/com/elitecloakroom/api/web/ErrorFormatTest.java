package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.elitecloakroom.api.user.PhoneNumber;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import({ErrorFormatTest.TestController.class, ErrorFormatTest.TestFilters.class})
class ErrorFormatTest {

    private static final String BASE = "/api/v1/test";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper jsonMapper;

    /** Exists only in tests, to cause every kind of error. */
    @RestController
    @RequestMapping("/api/v1/test")
    static class TestController {

        record Input(@NotBlank String name) {}

        @PostMapping(path = "/input", produces = MediaType.APPLICATION_JSON_VALUE)
        Input input(@Validated @RequestBody Input input) {
            return input;
        }

        @GetMapping("/number")
        int number(@RequestParam @Max(5) int value) {
            return value;
        }

        record Query(int page) {}

        @GetMapping("/query")
        int query(@Validated Query query) {
            return query.page();
        }

        @GetMapping("/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "";
        }

        @GetMapping("/failure")
        String failure() throws IOException {
            throw new IOException("secret detail\nfake log line");
        }

        /** Parses without catching, as any later address might. */
        @GetMapping("/phone")
        String phone(@RequestParam String number) {
            return PhoneNumber.parse(number).masked();
        }

        @GetMapping("/unavailable")
        String unavailable() {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "secret detail");
        }
    }

    /** Makes a request look as if its body came in chunks, without a length. */
    @TestConfiguration
    static class TestFilters {
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        Filter hideLength() {
            return (request, response, chain) -> {
                var http = (HttpServletRequest) request;
                boolean hide = http.getHeader("Test-Hide-Length") != null;
                chain.doFilter(hide ? new WithoutLength(http) : http, response);
            };
        }

        /** Fails outside every controller. */
        @Bean
        @Order(Ordered.LOWEST_PRECEDENCE)
        Filter fail() {
            return (request, response, chain) -> {
                if (((HttpServletRequest) request).getHeader("Test-Fail") != null) {
                    throw new IllegalStateException("secret detail");
                }
                chain.doFilter(request, response);
            };
        }

        private static final class WithoutLength extends HttpServletRequestWrapper {
            WithoutLength(HttpServletRequest request) {
                super(request);
            }

            @Override
            public long getContentLengthLong() {
                return -1;
            }
        }
    }

    @Test
    void unknownAddress() throws Exception {
        problem(get(BASE + "/unknown"), 404, "There is nothing at this address.");
    }

    @Test
    void wrongMethod() throws Exception {
        var response =
                problem(
                        get(BASE + "/input"),
                        405,
                        "This address does not support this HTTP method.");
        assertThat(response.getHeader(HttpHeaders.ALLOW)).isEqualTo("POST");
    }

    @Test
    void wrongContentType() throws Exception {
        problem(
                post(BASE + "/input").contentType(MediaType.TEXT_PLAIN).content("x"),
                415,
                "This content type is not supported.");
    }

    @Test
    void unavailableFormat() throws Exception {
        problem(
                input("{\"name\":\"a\"}").accept(MediaType.TEXT_HTML),
                406,
                "The answer is not available in the requested format.");
    }

    @Test
    void malformedJson() throws Exception {
        var response = problem(input("{bad"), 400, "The request is not valid.");
        assertThat(json(response).has("errors")).isFalse();
    }

    @Test
    void invalidBody() throws Exception {
        // The text must not depend on the language that the client asks for.
        var response =
                problem(
                        input("{\"name\":\" \"}").header(HttpHeaders.ACCEPT_LANGUAGE, "de"),
                        400,
                        "The request is not valid.");
        assertThat(json(response).get("errors").toString())
                .isEqualTo("[{\"field\":\"name\",\"message\":\"must not be blank\"}]");
    }

    @Test
    void invalidParameter() throws Exception {
        var response = problem(get(BASE + "/number?value=6"), 400, "The request is not valid.");
        assertThat(json(response).get("errors").toString())
                .contains("\"field\":\"value\"", "less than or equal to 5");
        problem(get(BASE + "/number?value=<b>"), 400, "The request is not valid.");
        problem(get(BASE + "/number"), 400, "The request is not valid.");
    }

    @Test
    void wrongTypeInQuery() throws Exception {
        var response = problem(get(BASE + "/query?page=x"), 400, "The request is not valid.");
        assertThat(json(response).get("errors").toString())
                .isEqualTo("[{\"field\":\"page\",\"message\":\"is not valid\"}]");
    }

    @Test
    void invalidPhoneNumberIsABadRequest(CapturedOutput output) throws Exception {
        for (String number :
                new String[] {"12345", "+15550100777", "98765x43210", "9".repeat(40)}) {
            var response =
                    problem(
                            get(BASE + "/phone").param("number", number),
                            400,
                            "Enter a valid 10-digit Indian mobile number.");
            assertThat(response.getContentAsString()).doesNotContain(number);
            assertThat(json(response).has("errors")).isFalse();
            assertThat(json(response).get("reason").asString()).isEqualTo("invalid-phone");
        }
        assertThat(output.toString()).doesNotContain("98765x43210").doesNotContain("ERROR");
        assertThat(send(get(BASE + "/phone").param("number", "98765 43210")).getStatus())
                .isEqualTo(200);
    }

    @Test
    void missingRole() throws Exception {
        problem(get(BASE + "/admin"), 403, "You are not allowed to do this.");
    }

    @Test
    void oversizedBody() throws Exception {
        String large = "{\"name\":\"" + "a".repeat(64 * 1024) + "\"}";
        problem(input(large), 413, "The request is too large.");
        problem(input(large).header("Test-Hide-Length", "1"), 413, "The request is too large.");
    }

    @Test
    void largestAllowedBody() throws Exception {
        String body = "{\"name\":\"" + "a".repeat(64 * 1024 - 11) + "\"}";
        assertThat(body).hasSize(64 * 1024);
        for (var request : List.of(input(body), input(body).header("Test-Hide-Length", "1"))) {
            assertThat(send(request).getStatus()).isEqualTo(200);
        }
    }

    @Test
    void unexpectedErrorIsLoggedButNotShown(CapturedOutput output) throws Exception {
        var response =
                problem(
                        get(BASE + "/failure"),
                        500,
                        "Something went wrong. Contact support and give the request ID.");

        String requestId = response.getHeader(RequestIdFilter.HEADER);
        // One line, although the message has a line break.
        assertThat(output.toString().lines().filter(line -> line.contains("secret detail")))
                .singleElement()
                .asString()
                .contains("\"requestId\":\"" + requestId + "\"", "\"level\":\"ERROR\"")
                .contains("java.io.IOException", "fake log line");
    }

    @Test
    void errorInFilterIsLoggedButNotShown(CapturedOutput output) throws Exception {
        var response =
                problem(
                        get(BASE + "/number?value=1").header("Test-Fail", "1"),
                        500,
                        "Something went wrong. Contact support and give the request ID.");
        assertThat(output).contains("secret detail", response.getHeader(RequestIdFilter.HEADER));
    }

    @Test
    void reasonOfServerErrorIsLoggedButNotShown(CapturedOutput output) throws Exception {
        problem(
                get(BASE + "/unavailable"),
                503,
                "This is not available right now. Try again in a minute.");
        assertThat(output).contains("secret detail");
    }

    private static MockHttpServletRequestBuilder input(String json) {
        return post(BASE + "/input").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user("student"))).andReturn().getResponse();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return jsonMapper.readTree(response.getContentAsString());
    }

    /** Checks everything that all errors have in common. */
    private MockHttpServletResponse problem(
            MockHttpServletRequestBuilder request, int status, String detail) throws Exception {
        MockHttpServletResponse response = send(request);
        JsonNode problem = json(response);
        String requestId = response.getHeader(RequestIdFilter.HEADER);

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(requestId).hasSize(36);
        assertThat(problem.propertyNames())
                .isSubsetOf(
                        "title", "status", "detail", "instance", "requestId", "errors", "reason");
        assertThat(problem.get("status").asInt()).isEqualTo(status);
        assertThat(problem.get("title").asString()).isNotBlank();
        assertThat(problem.get("detail").asString()).isEqualTo(detail);
        assertThat(problem.get("requestId").asString()).isEqualTo(requestId);
        assertThat(problem.get("instance").asString()).isEqualTo("urn:uuid:" + requestId);
        assertThat(response.getContentAsString())
                .doesNotContain("secret", "xception", "com.elite", "springframework", "/api/");
        return response;
    }
}
