package com.elitecloakroom.api.signup;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Rate limits of the sign-up addresses, from {@code app.sign-up} in application.yaml. They come on
 * top of the limits of the OTP service ({@code app.otp}), which also apply. Numbers of the security
 * design, so they are not in packages/config.
 *
 * @param codePerIpPerHour code requests (start and resend together) per client address in any hour
 * @param codePerPhonePerHour code requests (start and resend together) per phone in any hour
 * @param completePerIpPerHour attempts to finish a sign-up per client address in any hour
 */
@Validated
@ConfigurationProperties("app.sign-up")
public record SignUpProperties(
        @Min(1) @Max(1000) int codePerIpPerHour,
        @Min(1) @Max(100) int codePerPhonePerHour,
        @Min(1) @Max(1000) int completePerIpPerHour) {}
