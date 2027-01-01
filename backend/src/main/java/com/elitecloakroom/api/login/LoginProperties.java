package com.elitecloakroom.api.login;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the login addresses, from {@code app.login} in application.yaml. They are numbers of
 * the security design, so they are not in packages/config.
 *
 * @param maxFailedPasswords wrong passwords in a row after which password login stops for {@code
 *     lockDuration}
 * @param lockDuration how long password login stays stopped. OTP login still works
 * @param unknownFailureMemory how long wrong passwords for a phone or email without an account are
 *     remembered in Redis, so that such an identifier is "locked" like a real account
 * @param rateLimitWindow the window of the two limits below
 * @param passwordPerIp password logins per client address in the window, right or wrong
 * @param passwordPerIdentifier password logins per phone or email in the window, right or wrong,
 *     whether or not it has an account
 * @param minimumAnswerTime the least time every answer of the login code request takes, so a phone
 *     with an account (audit row and SMS) answers as fast as one without
 */
@Validated
@ConfigurationProperties("app.login")
public record LoginProperties(
        @Min(1) @Max(20) int maxFailedPasswords,
        @NotNull @DurationMin(minutes = 1) @DurationMax(hours = 24) Duration lockDuration,
        @NotNull @DurationMin(hours = 1) @DurationMax(days = 30) Duration unknownFailureMemory,
        @NotNull @DurationMin(minutes = 1) @DurationMax(hours = 24) Duration rateLimitWindow,
        @Min(1) @Max(1000) int passwordPerIp,
        @Min(1) @Max(1000) int passwordPerIdentifier,
        @NotNull @DurationMin(millis = 0) @DurationMax(seconds = 5) Duration minimumAnswerTime) {}
