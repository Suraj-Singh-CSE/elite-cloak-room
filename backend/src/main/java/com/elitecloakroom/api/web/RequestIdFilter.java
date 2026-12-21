package com.elitecloakroom.api.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request a random ID, which is in the answer, in error bodies and on every log line.
 * An ID sent by the client is ignored, so nobody can write text into the log or reuse an ID.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";

    private static final String KEY = "requestId";
    private static final String ATTRIBUTE = RequestIdFilter.class.getName();
    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    private final ProblemWriter problemWriter;

    RequestIdFilter(ProblemWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    /** Creates the ID when the server refuses a request before this filter runs. */
    static String requestId(HttpServletRequest request) {
        if (request.getAttribute(ATTRIBUTE) instanceof String requestId) {
            return requestId;
        }
        String requestId = UUID.randomUUID().toString();
        request.setAttribute(ATTRIBUTE, requestId);
        return requestId;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = requestId(request);
        response.setHeader(HEADER, requestId);
        MDC.put(KEY, requestId);
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException exception) {
            // Only errors from other filters get here. The server would log them without the ID.
            log.error("Request failed", exception);
            if (response.isCommitted()) {
                throw exception;
            }
            response.resetBuffer();
            problemWriter.write(request, response, HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            MDC.remove(KEY);
        }
    }
}
