package com.elitecloakroom.api.security;

import com.elitecloakroom.api.web.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CSRF protection for the addresses that the refresh cookie logs in to. A browser always sends
 * {@code Origin} with a POST, and a website cannot change it. A request is let through only if it
 * has exactly one {@code Origin} that is exactly one of {@code WEB_ORIGIN}. A request without one
 * (from a program, or an old browser) is refused too.
 */
class OriginCheckFilter extends OncePerRequestFilter {

    private final RequestMatcher protectedRequests;
    private final List<String> allowedOrigins;
    private final ProblemWriter problemWriter;

    OriginCheckFilter(
            RequestMatcher protectedRequests,
            List<String> allowedOrigins,
            ProblemWriter problemWriter) {
        this.protectedRequests = protectedRequests;
        this.allowedOrigins = List.copyOf(allowedOrigins);
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (protectedRequests.matches(request) && !fromTheWebsite(request)) {
            problemWriter.write(request, response, HttpStatus.FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean fromTheWebsite(HttpServletRequest request) {
        List<String> origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        return origins.size() == 1 && allowedOrigins.contains(origins.getFirst());
    }
}
