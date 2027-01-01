package com.elitecloakroom.api.otp;

import java.time.Duration;

/**
 * The answer of {@link OtpService#request}. It says nothing about accounts: the service does not
 * know whether the phone has one.
 *
 * @param status what happened
 * @param retryAfter how long until the next code may be requested, for a timer in the UI; after
 *     {@code SENT} this is the resend cooldown
 * @param validFor how long the code can be used; zero unless {@code SENT}
 */
public record OtpRequestResult(Status status, Duration retryAfter, Duration validFor) {

    public enum Status {
        /**
         * A new code was sent. An earlier code for the same phone and purpose no longer works. From
         * {@link OtpService#requestWithoutSending}: a code would have been sent, and the cooldown
         * has started; nothing was sent and earlier codes are untouched.
         */
        SENT,
        /** A code was sent less than the cooldown ago. Nothing was sent. */
        COOLDOWN,
        /** Too many codes for this phone or from this address. Nothing was sent. */
        LIMITED
    }

    public boolean sent() {
        return status == Status.SENT;
    }
}
