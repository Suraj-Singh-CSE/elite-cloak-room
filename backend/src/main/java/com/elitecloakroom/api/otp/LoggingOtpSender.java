package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes the code to the log instead of sending it, for development on your own computer and for
 * the staging server, which has no SMS provider and only test data. It is used only with {@code
 * app.otp.sender=log} and {@code app.otp.allow-log-sender=true}, and says so with a warning when
 * the API starts. Never in production, where {@link com.elitecloakroom.api.environment.Deployment}
 * refuses it: anyone who can read the log could log in as anyone.
 */
class LoggingOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingOtpSender.class);

    LoggingOtpSender() {
        log.warn(
                "OTP codes are written to the log (app.otp.sender=log). For development and the"
                        + " staging server only: never use this on a server with real users.");
    }

    @Override
    public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
        log.info(
                "Development OTP for {} ({}), valid for {} s: {}",
                phone.masked(),
                purpose,
                validFor.toSeconds(),
                code);
    }
}
