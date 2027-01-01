package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/** The answer of a {@link PaymentException}: the usual problem JSON of {@link Problems}. */
final class PaymentErrors {

    private PaymentErrors() {}

    static ResponseEntity<ProblemDetail> answer(
            PaymentException refused, HttpServletRequest request) {
        ProblemDetail problem = Problems.create(refused.status(), request);
        if (refused.detail() != null) {
            problem.setDetail(refused.detail());
        }
        if (refused.reason() != null) {
            problem.setProperty("reason", refused.reason().key());
        }
        ResponseEntity.BodyBuilder answer =
                ResponseEntity.status(refused.status())
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (refused.retryAfter() != null) {
            long seconds = Math.max(1, refused.retryAfter().toSeconds());
            problem.setProperty("retryAfter", seconds);
            answer.header(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
        }
        return answer.body(problem);
    }
}
