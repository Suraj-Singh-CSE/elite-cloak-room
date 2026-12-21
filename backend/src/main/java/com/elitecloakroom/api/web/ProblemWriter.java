package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
        // Repeated here for errors that end before Spring Security adds the headers.
        response.setHeader(RequestIdFilter.HEADER, RequestIdFilter.requestId(request));
        securityHeaders.writeHeaders(request, response);

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8);
        response.getWriter().write(jsonMapper.writeValueAsString(Problems.create(status, request)));
    }
}
