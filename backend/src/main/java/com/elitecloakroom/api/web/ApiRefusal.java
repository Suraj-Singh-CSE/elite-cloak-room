package com.elitecloakroom.api.web;

import java.io.Serial;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;

/**
 * An expected refusal with the answer the client gets: a status, an optional {@link ErrorReason}, a
 * fixed detail written in the code, and optional extra properties (such as {@code errors} or the
 * visit a slot refusal is about). {@code ApiExceptionHandler} turns it into the usual problem JSON.
 *
 * <p>Never put input, a value from the database or an exception message in the detail or the
 * properties: only texts and constants written in the code, and field names.
 */
public final class ApiRefusal extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    /** One field that is not valid; the value is never repeated. */
    public record FieldProblem(String field, String message) {}

    private final HttpStatus status;
    private final ErrorReason reason;
    private final String detail;
    private final transient Map<String, Object> properties;
    private final transient Duration retryAfter;

    private ApiRefusal(
            HttpStatus status,
            ErrorReason reason,
            String detail,
            Map<String, Object> properties,
            Duration retryAfter) {
        super(reason == null ? status.name() : reason.key(), null, false, false);
        this.status = Objects.requireNonNull(status, "status");
        this.reason = reason;
        this.detail = detail;
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.retryAfter = retryAfter;
    }

    /** A refusal with a reason and a fixed text. */
    public static ApiRefusal of(HttpStatus status, ErrorReason reason, String detail) {
        return new ApiRefusal(
                status, Objects.requireNonNull(reason, "reason"), detail, Map.of(), null);
    }

    /** The same with extra properties, such as {@code visit: "RETURN"}. */
    public static ApiRefusal of(
            HttpStatus status, ErrorReason reason, String detail, Map<String, Object> properties) {
        return new ApiRefusal(
                status, Objects.requireNonNull(reason, "reason"), detail, properties, null);
    }

    /** 404 without a reason: something of another user looks exactly like nothing. */
    public static ApiRefusal notFound() {
        return new ApiRefusal(HttpStatus.NOT_FOUND, null, null, Map.of(), null);
    }

    /** 400 {@code invalid} with the fields that are wrong. */
    public static ApiRefusal invalid(List<FieldProblem> problems) {
        if (problems.isEmpty()) {
            throw new IllegalArgumentException("An invalid request names at least one field");
        }
        return new ApiRefusal(
                HttpStatus.BAD_REQUEST,
                ErrorReason.INVALID,
                "Some fields are not valid.",
                Map.of("errors", List.copyOf(problems)),
                null);
    }

    /** 400 {@code invalid} for one field. */
    public static ApiRefusal invalid(String field, String message) {
        return invalid(List.of(new FieldProblem(field, message)));
    }

    /** 429 {@code too-many-attempts} with {@code retryAfter} and {@code Retry-After}. */
    public static ApiRefusal tooManyAttempts(Duration retryAfter) {
        return new ApiRefusal(
                HttpStatus.TOO_MANY_REQUESTS,
                ErrorReason.TOO_MANY_ATTEMPTS,
                null,
                Map.of(),
                Objects.requireNonNull(retryAfter, "retryAfter"));
    }

    public HttpStatus status() {
        return status;
    }

    /** {@code null} for an answer told apart by its status only. */
    public ErrorReason reason() {
        return reason;
    }

    /** {@code null} for the text of the status. */
    public String detail() {
        return detail;
    }

    public Map<String, Object> properties() {
        return properties;
    }

    /** {@code null} unless 429. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
