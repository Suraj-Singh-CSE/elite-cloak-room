package com.elitecloakroom.api.security;

import com.elitecloakroom.api.web.ProblemWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;

/** Answers a refused origin in the usual error format. Spring would send plain text. */
class ProblemCorsProcessor extends DefaultCorsProcessor {

    private final ProblemWriter problemWriter;

    ProblemCorsProcessor(ProblemWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    @Override
    public boolean processRequest(
            CorsConfiguration configuration,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        boolean allowed = super.processRequest(configuration, request, response);
        if (!allowed) {
            problemWriter.write(request, response, HttpStatus.FORBIDDEN);
        }
        return allowed;
    }

    @Override
    protected void rejectRequest(ServerHttpResponse response) {
        // processRequest writes the answer.
    }
}
