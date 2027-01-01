package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.web.ApiRefusal;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The limits per user of the booking and address addresses, counted together: {@code
 * app.booking.writes-per-user-per-minute} changes and {@code reads-per-user-per-minute} reads in
 * any minute. Checked before anything else, refused requests included. Redis down: 503, as
 * everywhere.
 */
@Component
public class StudentRateLimits {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final RateLimiter rateLimiter;
    private final BookingApiProperties properties;

    StudentRateLimits(RateLimiter rateLimiter, BookingApiProperties properties) {
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    /**
     * @throws ApiRefusal 429 {@code too-many-attempts} above the limit
     */
    public void write(UUID userId) {
        check("booking-write-user", userId, properties.writesPerUserPerMinute());
    }

    /**
     * @throws ApiRefusal 429 {@code too-many-attempts} above the limit
     */
    public void read(UUID userId) {
        check("booking-read-user", userId, properties.readsPerUserPerMinute());
    }

    private void check(String bucket, UUID userId, int limit) {
        RateLimitDecision decision = rateLimiter.check(bucket, userId.toString(), limit, MINUTE);
        if (!decision.allowed()) {
            throw ApiRefusal.tooManyAttempts(decision.retryAfter());
        }
    }
}
