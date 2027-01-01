package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Writes an error answer from a filter, where {@link ApiExceptionHandler} does not run. */
@Component
public class ProblemWriter {

    private final JsonMapper jsonMapper;
    private final HeaderWriter securityHeaders;

    ProblemWriter(JsonMapper jsonMapper, ApiProperties properties) {
        this.jsonMapper = jsonMapper;
        this.securityHeaders =
                SecurityHeaders.create(SecurityHeaders.API_POLICY, properties.hsts());
    }

    public void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status)
            throws IOException {
        write(request, response, Problems.create(status, request));
    }

    /**
     * An error answer with its own text and extra properties, for an answer that the website shows
     * in its own way, such as a wrong password. The text and the properties are written in the
     * code: never a value from the request, an exception message or a secret.
     *
     * @param detail the text for the person, instead of the one of the status
     * @param properties added to the body, such as {@code code} or {@code retryAfter}
     */
    public void write(
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String detail,
            Map<String, ?> properties)
            throws IOException {
        ProblemDetail problem = Problems.create(status, request, detail);
        properties.forEach(problem::setProperty);
        write(request, response, problem);
    }

    private void write(
            HttpServletRequest request, HttpServletResponse response, ProblemDetail problem)
            throws IOException {
        HttpStatus status = HttpStatus.valueOf(problem.getStatus());
        // Repeated here for errors that end before Spring Security adds the headers.
        response.setHeader(RequestIdFilter.HEADER, RequestIdFilter.requestId(request));
        securityHeaders.writeHeaders(request, response);

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8);
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
