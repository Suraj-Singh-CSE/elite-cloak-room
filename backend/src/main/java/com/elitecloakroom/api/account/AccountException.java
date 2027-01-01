package com.elitecloakroom.api.account;

import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.web.ErrorReason;
import java.time.Duration;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * An expected refusal of the account addresses, with the answer the client gets. The texts are
 * fixed here; none comes from the request.
 */
final class AccountException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;
    private final ErrorReason reason;
    private final String detail;
    private final transient Duration retryAfter;
    private final transient Set<PasswordPolicy.Problem> problems;

    private AccountException(
            HttpStatus status,
            ErrorReason reason,
            String detail,
            Duration retryAfter,
            Set<PasswordPolicy.Problem> problems) {
        super(reason.key(), null, false, false);
        this.status = status;
        this.reason = reason;
        this.detail = detail;
        this.retryAfter = retryAfter;
        this.problems = problems == null ? Set.of() : Set.copyOf(problems);
    }

    static AccountException tooManyAttempts(Duration retryAfter) {
        return new AccountException(
                HttpStatus.TOO_MANY_REQUESTS,
                ErrorReason.TOO_MANY_ATTEMPTS,
                null,
                retryAfter,
                null);
    }

    static AccountException loginEnded() {
        return new AccountException(
                HttpStatus.UNAUTHORIZED, ErrorReason.LOGIN_ENDED, null, null, null);
    }

    static AccountException accountNotActive() {
        return new AccountException(
                HttpStatus.FORBIDDEN, ErrorReason.ACCOUNT_NOT_ACTIVE, null, null, null);
    }

    static AccountException noPassword() {
        return new AccountException(
                HttpStatus.CONFLICT,
                ErrorReason.NO_PASSWORD,
                "This account has no password yet. Use Forgot password to set one.",
                null,
                null);
    }

    static AccountException currentPasswordWrong() {
        return new AccountException(
                HttpStatus.BAD_REQUEST,
                ErrorReason.CURRENT_PASSWORD_WRONG,
                "The current password is wrong.",
                null,
                null);
    }

    static AccountException passwordChangedMeanwhile() {
        return new AccountException(
                HttpStatus.CONFLICT,
                ErrorReason.PASSWORD_CHANGED_MEANWHILE,
                "The password was changed in the meantime. Try again.",
                null,
                null);
    }

    static AccountException passwordRejected(Set<PasswordPolicy.Problem> problems) {
        return new AccountException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                ErrorReason.PASSWORD_RULES,
                "The new password does not follow the rules.",
                null,
                problems);
    }

    /** One answer for a wrong code, an expired code, no code and no account. */
    static AccountException codeRejected() {
        return new AccountException(
                HttpStatus.BAD_REQUEST,
                ErrorReason.CODE_NOT_ACCEPTED,
                "The code is wrong or has expired.",
                null,
                null);
    }

    /** One answer for an unknown, used, expired or badly formed ticket. */
    static AccountException ticketRejected() {
        return new AccountException(
                HttpStatus.BAD_REQUEST,
                ErrorReason.VERIFICATION_EXPIRED,
                "This reset has expired. Ask for a new code.",
                null,
                null);
    }

    static AccountException identifierInvalid() {
        return new AccountException(
                HttpStatus.BAD_REQUEST,
                ErrorReason.IDENTIFIER_INVALID,
                "Enter a mobile number or an email address.",
                null,
                null);
    }

    HttpStatus status() {
        return status;
    }

    ErrorReason reason() {
        return reason;
    }

    /** {@code null} for the text of the status. */
    String detail() {
        return detail;
    }

    /** {@code null} unless 429. */
    Duration retryAfter() {
        return retryAfter;
    }

    Set<PasswordPolicy.Problem> problems() {
        return problems;
    }
}
