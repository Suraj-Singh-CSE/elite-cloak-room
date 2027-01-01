package com.elitecloakroom.api.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Collection;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Real HTTP requests to the API of a test. */
final class Http {

    static final String WEBSITE = "https://www.example.com";

    private final HttpClient client = HttpClient.newHttpClient();
    private final int port;
    private final JsonMapper jsonMapper;

    Http(int port, JsonMapper jsonMapper) {
        this.port = port;
        this.jsonMapper = jsonMapper;
    }

    HttpRequest.Builder post(String path, Object body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(jsonMapper.writeValueAsString(body)));
    }

    HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }

    static String header(HttpResponse<?> response, String name) {
        assertThat(response.headers().allValues(name)).as(name).hasSize(1);
        return response.headers().allValues(name).getFirst();
    }

    /** A problem answer with this status and reason, without any of the secrets. */
    JsonNode assertProblem(
            HttpResponse<String> response, int status, String reason, Collection<String> secrets) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(header(response, "Content-Type")).startsWith("application/problem+json");
        JsonNode body = json(response);
        assertThat(body.get("status").asInt()).isEqualTo(status);
        assertThat(body.get("requestId").asString()).isEqualTo(header(response, "X-Request-Id"));
        if (reason != null) {
            assertThat(body.get("reason").asString()).isEqualTo(reason);
        }
        for (String secret : secrets) {
            assertThat(response.body()).doesNotContain(secret);
        }
        return body;
    }
}
