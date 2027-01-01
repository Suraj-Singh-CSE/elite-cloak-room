package com.elitecloakroom.api.otp;

/**
 * The answer of {@link OtpService#verify}.
 *
 * @param status what happened
 * @param attemptsLeft wrong tries left for this code; zero unless {@code WRONG_CODE}
 */
public record OtpVerifyResult(Status status, int attemptsLeft) {

    public enum Status {
        /** The code was right. It is used up and works no second time. */
        VERIFIED,
        /** The code was wrong, and the same code can be tried again {@code attemptsLeft} times. */
        WRONG_CODE,
        /**
         * There is no code to check: it expired, was used, was replaced or had too many wrong
         * tries, or none was sent. A new one is needed. A wrong last try also ends here.
         */
        NEW_CODE_NEEDED
    }

    public boolean verified() {
        return status == Status.VERIFIED;
    }
}
