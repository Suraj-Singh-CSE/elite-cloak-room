package com.elitecloakroom.api.otp;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the OTP service, from {@code app.otp} in application.yaml. They are numbers of the
 * security design, not business values, so they are not in packages/config.
 *
 * @param validFor how long a code can be used
 * @param maxAttempts wrong tries per code; then the code is deleted and a new one is needed
 * @param resendCooldown wait between two codes for the same phone and purpose
 * @param perPhonePerHour codes per phone in any hour, for all purposes together
 * @param perPhonePerDay codes per phone in any 24 hours
 * @param perIpPerHour code requests per client address in any hour
 * @param verifyPerIpPerHour code checks per client address in any hour, for all phones together
 * @param sender who delivers the codes
 * @param allowLogSender must also be true for {@code sender: log}
 * @param testNumbers staging and development only: numbers whose code is always {@value
 *     OtpTestNumbers#FIXED_CODE} and that get no message ({@link OtpTestNumbers}). Empty by
 *     default; refused in production
 */
@Validated
@ConfigurationProperties("app.otp")
public record OtpProperties(
        @NotNull Duration validFor,
        @Min(1) @Max(10) int maxAttempts,
        @NotNull Duration resendCooldown,
        @Min(1) @Max(100) int perPhonePerHour,
        @Min(1) @Max(1000) int perPhonePerDay,
        @Min(1) @Max(1000) int perIpPerHour,
        @Min(1) @Max(1000) int verifyPerIpPerHour,
        @NotNull Sender sender,
        boolean allowLogSender,
        @NotNull @DefaultValue List<String> testNumbers) {

    /** Who delivers the codes. */
    public enum Sender {
        /** Nobody: a request fails with 503. The default, until a provider is set up. */
        DISABLED,
        /** The log of the API. For your own computer only. */
        LOG
    }
}
