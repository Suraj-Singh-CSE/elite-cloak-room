package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Builds the body of every error answer (RFC 9457). The text depends only on the status, so an
 * answer cannot reveal an exception message, a class name or part of the request. A controller may
 * replace the detail with a fixed text of its own, written in the code, never one that contains
 * input or an exception message.
 */
public final class Problems {

    private Problems() {}

    public static ProblemDetail create(HttpStatus status, HttpServletRequest request) {
        return create(status, request, detail(status));
    }

    /**
     * The same with a fixed text of the controller instead of the one of the status, such as "The
     * phone/email or password is wrong." The text is written in the code: never a value from the
     * request, an exception message or a secret.
     */
    public static ProblemDetail create(
            HttpStatus status, HttpServletRequest request, String detail) {
        String requestId = RequestIdFilter.requestId(request);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        // Spring would otherwise put the path of the request here.
        problem.setInstance(URI.create("urn:uuid:" + requestId));
        problem.setProperty("requestId", requestId);
        return problem;
    }

    private static String detail(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "The request is not valid.";
            case UNAUTHORIZED -> "You need to log in first.";
            case FORBIDDEN -> "You are not allowed to do this.";
            case NOT_FOUND -> "There is nothing at this address.";
            case METHOD_NOT_ALLOWED -> "This address does not support this HTTP method.";
            case NOT_ACCEPTABLE -> "The answer is not available in the requested format.";
            case CONTENT_TOO_LARGE -> "The request is too large.";
            case UNSUPPORTED_MEDIA_TYPE -> "This content type is not supported.";
            case TOO_MANY_REQUESTS -> "Too many attempts. Wait a little and try again.";
            case SERVICE_UNAVAILABLE -> "This is not available right now. Try again in a minute.";
            default ->
                    status.is5xxServerError()
                            ? "Something went wrong. Contact support and give the request ID."
                            : "The request could not be handled.";
        };
    }
}
