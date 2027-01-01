package com.elitecloakroom.api.otp;

import java.time.Duration;

/**
 * The answer of {@link OtpService#verify}.
 *
 * <p>An address that checks codes must not tell the person which of {@code WRONG_CODE} and {@code
 * NEW_CODE_NEEDED} it got in a way that reveals whether a code is waiting for a phone they do not
 * own; see backend/README.md.
 *
 * @param status what happened
 * @param attemptsLeft wrong tries left for this code; zero unless {@code WRONG_CODE}
 * @param retryAfter how long to wait; zero unless {@code LIMITED}. For the {@code Retry-After}
 *     header of the 429 answer
 */
public record OtpVerifyResult(Status status, int attemptsLeft, Duration retryAfter) {

    public enum Status {
        /** The code was right. It is used up and works no second time. */
        VERIFIED,
        /** The code was wrong, and the same code can be tried again {@code attemptsLeft} times. */
        WRONG_CODE,
        /**
         * There is no code to check: it expired, was used, was replaced or had too many wrong
         * tries, or none was sent. A new one is needed. A wrong last try also ends here.
         */
        NEW_CODE_NEEDED,
        /**
         * Too many checks from this client address. Nothing was checked and no try was counted, so
         * the answer says nothing about the code. Answer 429.
         */
        LIMITED
    }

    public boolean verified() {
        return status == Status.VERIFIED;
    }
}
