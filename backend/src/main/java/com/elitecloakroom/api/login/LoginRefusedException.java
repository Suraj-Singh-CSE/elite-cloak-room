package com.elitecloakroom.api.login;

import java.time.Duration;
import java.util.Objects;
import org.springframework.http.HttpStatus;

/**
 * A login was refused. The client gets the status, the {@code reason} key and the text of the
 * {@link Kind}, never the reason behind it: an unknown phone, a missing password and a wrong
 * password are all {@code WRONG_CREDENTIALS}. The message of the exception names the kind only.
 */
public class LoginRefusedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** What the client is told. */
    public enum Kind {
        /** The phone/email is unknown, the account has no password, or the password is wrong. */
        WRONG_CREDENTIALS(
                HttpStatus.UNAUTHORIZED,
                "wrong-credentials",
                "The phone/email or password is wrong."),
        /** Too many wrong passwords: password login is stopped for a while. */
        PASSWORD_LOGIN_LOCKED(
                HttpStatus.TOO_MANY_REQUESTS,
                "password-login-paused",
                "Too many wrong passwords. For your security, password login is paused. Log in"
                        + " with a code sent to your phone, or try again later."),
        /** The code is wrong, expired, used up or was never sent, or the account cannot log in. */
        OTP_INVALID(
                HttpStatus.UNAUTHORIZED, "code-not-accepted", "The code is wrong or has expired."),
        /** A code was sent a moment ago. */
        OTP_COOLDOWN(
                HttpStatus.TOO_MANY_REQUESTS,
                "resend-cooldown",
                "A code was sent a moment ago. Wait, then try again."),
        /** A rate limit refused the request. */
        RATE_LIMITED(
                HttpStatus.TOO_MANY_REQUESTS,
                "too-many-attempts",
                "Too many attempts. Wait a little and try again.");

        private final HttpStatus status;
        private final String key;
        private final String detail;

        Kind(HttpStatus status, String key, String detail) {
            this.status = status;
            this.key = key;
            this.detail = detail;
        }

        public HttpStatus status() {
            return status;
        }

        /**
         * The {@code reason} of the answer, for the website to choose a message; the same keys as
         * sign-up where the meaning is the same ({@code too-many-attempts}, {@code
         * code-not-accepted}).
         */
        public String key() {
            return key;
        }

        /** The text for the person. */
        public String detail() {
            return detail;
        }
    }

    private final Kind kind;
    private final Duration retryAfter;

    LoginRefusedException(Kind kind) {
        this(kind, Duration.ZERO);
    }

    /**
     * @param retryAfter for the {@code Retry-After} header of a 429; zero for none
     */
    LoginRefusedException(Kind kind, Duration retryAfter) {
        super("Login refused: " + kind.name());
        this.kind = Objects.requireNonNull(kind, "kind");
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
    }

    public Kind getKind() {
        return kind;
    }

    /** Zero if the client need not wait. */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
