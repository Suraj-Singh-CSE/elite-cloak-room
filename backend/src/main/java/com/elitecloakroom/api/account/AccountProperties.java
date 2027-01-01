package com.elitecloakroom.api.account;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Numbers of the security design for changing and resetting a password, from {@code app.account} in
 * application.yaml. The limits of asking for a reset code are those of {@code app.otp}, so that an
 * unknown number is limited exactly like a known one.
 *
 * @param changePerUser attempts to change the password per user in {@code changeWindow}
 * @param changeWindow the window of {@code changePerUser}
 * @param verifyPerIpPerHour checks of a reset code per client address in any hour
 * @param verifyPerIdentifierPerHour checks of a reset code per number or email in any hour
 * @param resetPerIpPerHour new passwords set with a ticket per client address in any hour
 * @param ticketValidFor how long the ticket of a checked reset code can be used
 * @param minimumAnswerTime the shortest time of an answer to asking for or checking a reset code,
 *     so that a known number cannot be told from an unknown one by the time of the answer
 */
@Validated
@ConfigurationProperties("app.account")
public record AccountProperties(
        @Min(1) @Max(100) int changePerUser,
        @NotNull Duration changeWindow,
        @Min(1) @Max(1000) int verifyPerIpPerHour,
        @Min(1) @Max(100) int verifyPerIdentifierPerHour,
        @Min(1) @Max(1000) int resetPerIpPerHour,
        @NotNull Duration ticketValidFor,
        @NotNull Duration minimumAnswerTime) {}
