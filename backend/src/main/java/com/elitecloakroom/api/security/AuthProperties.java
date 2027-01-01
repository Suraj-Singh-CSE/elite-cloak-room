package com.elitecloakroom.api.security;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of login, from {@code app.auth} in application.yaml. The signing keys are not here:
 * {@link JwtKeys} reads them, so that a mistake in another value never prints a key.
 *
 * @param issuer {@code iss} of every access token
 * @param audience {@code aud} of every access token
 * @param accessTokenLifetime how long an access token is valid: at most 15 minutes
 * @param refreshTokenLifetime how long a login lasts. Rotating the refresh token keeps the end
 * @param clockSkew how far the clocks of two servers may differ when a token is checked
 * @param refreshReuseGrace how long a rotated refresh token is refused without ending its family,
 *     because two tabs of the same browser refreshed at the same moment
 * @param passwordHashConcurrency how many passwords may be hashed at the same time. Each hash takes
 *     19 MiB of memory
 * @param randomJwtSecret use a new random key when {@code JWT_SECRET} is not set. Only for your own
 *     computer: every token stops working when the API restarts
 */
@Validated
@ConfigurationProperties("app.auth")
public record AuthProperties(
        @NotBlank String issuer,
        @NotBlank String audience,
        @NotNull @DurationMin(minutes = 1) @DurationMax(minutes = 15) Duration accessTokenLifetime,
        @NotNull @DurationMin(hours = 1) @DurationMax(days = 90) Duration refreshTokenLifetime,
        @NotNull @DurationMin(seconds = 0) @DurationMax(seconds = 30) Duration clockSkew,
        @NotNull @DurationMin(seconds = 0) @DurationMax(seconds = 30) Duration refreshReuseGrace,
        @Min(1) @Max(64) int passwordHashConcurrency,
        boolean randomJwtSecret) {}
