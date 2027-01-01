package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes the code to the log instead of sending it, for development on your own computer. It is
 * used only with {@code app.otp.sender=log} and {@code app.otp.allow-log-sender=true}, and says so
 * with a warning when the API starts. Never on a server: anyone who can read the log could log in
 * as anyone.
 */
class LoggingOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingOtpSender.class);

    LoggingOtpSender() {
        log.warn(
                "OTP codes are written to the log (app.otp.sender=log). For development only:"
                        + " never use this on a server.");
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
