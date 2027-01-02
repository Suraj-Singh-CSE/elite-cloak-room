package com.elitecloakroom.api.booking;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The booking and address addresses (part 3.3), from {@code app.booking} in application.yaml.
 *
 * @param maxOpenBookings bookings a student may have in DRAFT or AWAITING_PAYMENT at once
 * @param maxAddresses saved addresses a student may have that are not archived
 * @param paymentGrace how long after its price expired a booking waiting for payment keeps its
 *     places, so that a UPI payment started just before the expiry can still be confirmed
 * @param draftExpiresAfter a draft untouched this long becomes EXPIRED
 * @param writesPerUserPerMinute changes (bookings and addresses together) per user in any minute
 * @param readsPerUserPerMinute reads (bookings and addresses together) per user in any minute
 * @param expiryJob the job that moves expired prices back to DRAFT and expires old drafts
 */
@Validated
@ConfigurationProperties("app.booking")
public record BookingApiProperties(
        @DefaultValue("3") @Min(1) @Max(20) int maxOpenBookings,
        @DefaultValue("10") @Min(1) @Max(50) int maxAddresses,
        @NotNull @DefaultValue("15m") @DurationMin(millis = 0) @DurationMax(hours = 24)
                Duration paymentGrace,
        @NotNull @DefaultValue("30d") @DurationMin(hours = 1) @DurationMax(days = 366)
                Duration draftExpiresAfter,
        @DefaultValue("60") @Min(1) @Max(10_000) int writesPerUserPerMinute,
        @DefaultValue("120") @Min(1) @Max(10_000) int readsPerUserPerMinute,
        @NotNull @Valid @DefaultValue ExpiryJob expiryJob) {

    /**
     * @param enabled whether the job runs on this server (tests switch it off and run it by hand)
     * @param every the pause between two runs
     * @param batch the most bookings of each kind one run handles; the rest wait for the next run
     */
    public record ExpiryJob(
            @DefaultValue("true") boolean enabled,
            @NotNull @DefaultValue("1m") @DurationMin(seconds = 5) @DurationMax(hours = 1)
                    Duration every,
            @DefaultValue("200") @Min(1) @Max(10_000) int batch) {}
}
