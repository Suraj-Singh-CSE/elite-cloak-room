package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Writes an error answer from a filter, where {@link ApiExceptionHandler} does not run. */
@Component
public class ProblemWriter {

    private static final Set<String> RESERVED =
            Set.of("type", "title", "status", "detail", "instance", "requestId");

    private final JsonMapper jsonMapper;
    private final HeaderWriter securityHeaders;

    ProblemWriter(JsonMapper jsonMapper, ApiProperties properties) {
        this.jsonMapper = jsonMapper;
        this.securityHeaders =
                SecurityHeaders.create(SecurityHeaders.API_POLICY, properties.hsts());
    }

    public void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status)
            throws IOException {
        write(request, response, status, null, Map.of());
    }

    /**
     * The same, with a detail and extra properties of the caller, such as a machine-readable {@code
     * code} for the website. Both must be fixed texts or values chosen by the code: never an
     * exception message, a password, a code or a token, and never a value that the client sent.
     *
     * @param detail replaces the text of the status, or {@code null} to keep it
     * @param properties extra members of the body; {@code type}, {@code title}, {@code status},
     *     {@code detail}, {@code instance} and {@code requestId} cannot be replaced
     */
    public void write(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String detail,
            Map<String, ?> properties)
            throws IOException {
        // Repeated here for errors that end before Spring Security adds the headers.
        response.setHeader(RequestIdFilter.HEADER, RequestIdFilter.requestId(request));
        securityHeaders.writeHeaders(request, response);

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8);
        ProblemDetail problem = Problems.create(status, request);
        if (detail != null) {
            problem.setDetail(detail);
        }
        properties.forEach(
                (name, value) -> {
                    if (RESERVED.contains(name)) {
                        throw new IllegalArgumentException(
                                "A problem property is reserved: " + name);
                    }
                    problem.setProperty(name, value);
                });
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
