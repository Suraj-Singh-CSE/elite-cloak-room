package com.elitecloakroom.api.signup;

import com.elitecloakroom.api.web.ErrorReason;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;

/**
 * A sign-up request that is refused with a known answer. The detail is a fixed text written here,
 * never input or the message of another exception, so it is safe to show.
 */
class SignUpException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** One value that is not valid. The message never repeats the value. */
    record FieldProblem(String field, String message) {}

    /** What went wrong, for the client to choose a screen: the status, a key and a text. */
    enum Reason {
        INVALID(HttpStatus.BAD_REQUEST, ErrorReason.INVALID, "Check the highlighted fields."),
        TOO_MANY(
                HttpStatus.TOO_MANY_REQUESTS,
                ErrorReason.TOO_MANY_ATTEMPTS,
                "Too many attempts. Wait a little and try again."),
        CODE_NOT_ACCEPTED(
                HttpStatus.BAD_REQUEST,
                ErrorReason.CODE_NOT_ACCEPTED,
                "That code didn't work. Check it or request a new one."),
        TICKET_NOT_VALID(
                HttpStatus.BAD_REQUEST,
                ErrorReason.VERIFICATION_EXPIRED,
                "Your phone check has expired. Verify your number again."),
        PHONE_TAKEN(
                HttpStatus.CONFLICT,
                ErrorReason.PHONE_NOT_AVAILABLE,
                "This number can't be used to sign up. Try logging in."),
        EMAIL_TAKEN(
                HttpStatus.CONFLICT,
                ErrorReason.EMAIL_NOT_AVAILABLE,
                "This email address can't be used. Use another one or leave it empty.");

        final HttpStatus status;
        final ErrorReason reason;
        final String detail;

        Reason(HttpStatus status, ErrorReason reason, String detail) {
            this.status = status;
            this.reason = reason;
            this.detail = detail;
        }
    }

    private final transient Reason reason;
    private final transient List<FieldProblem> fieldProblems;
    private final transient Duration retryAfter;

    private SignUpException(Reason reason, List<FieldProblem> fieldProblems, Duration retryAfter) {
        super(reason.reason.key());
        this.reason = reason;
        this.fieldProblems = List.copyOf(fieldProblems);
        this.retryAfter = retryAfter;
    }

    static SignUpException of(Reason reason) {
        return new SignUpException(reason, List.of(), null);
    }

    static SignUpException invalid(List<FieldProblem> problems) {
        return new SignUpException(Reason.INVALID, problems, null);
    }

    static SignUpException tooMany(Duration retryAfter) {
        return new SignUpException(
                Reason.TOO_MANY, List.of(), Objects.requireNonNull(retryAfter, "retryAfter"));
    }

    Reason reason() {
        return reason;
    }

    List<FieldProblem> fieldProblems() {
        return fieldProblems;
    }

    /** Only for {@code TOO_MANY}: whole seconds, at least one. Otherwise {@code null}. */
    Duration retryAfter() {
        return retryAfter;
    }
}
