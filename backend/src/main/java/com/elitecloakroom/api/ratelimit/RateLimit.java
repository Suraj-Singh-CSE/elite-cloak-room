package com.elitecloakroom.api.ratelimit;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * At most {@code limit} allowed calls for one subject in any period of {@code window}.
 *
 * @param bucket what is limited, such as {@code otp-phone-hour}: lower case, digits and dashes
 * @param subject who is limited, such as a phone number or {@link
 *     com.elitecloakroom.api.web.ClientIp#rateLimitSubject}. It is never stored: Redis gets only
 *     its HMAC with the server secret
 * @param limit 1 to {@value #MAX_LIMIT}
 * @param window 1 millisecond to 7 days
 */
public record RateLimit(String bucket, String subject, int limit, Duration window) {

    /** Redis keeps one entry per allowed call, so the limit is kept small. */
    public static final int MAX_LIMIT = 1000;

    private static final Duration MAX_WINDOW = Duration.ofDays(7);
    private static final Pattern BUCKET = Pattern.compile("[a-z][a-z0-9-]{0,39}");

    public RateLimit {
        Objects.requireNonNull(bucket, "bucket");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(window, "window");
        if (!BUCKET.matcher(bucket).matches()) {
            throw new IllegalArgumentException("A bucket is a short lower-case name");
        }
        if (subject.isEmpty()) {
            throw new IllegalArgumentException("A rate limit needs a subject");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("A limit is between 1 and " + MAX_LIMIT);
        }
        if (window.toMillis() < 1 || window.compareTo(MAX_WINDOW) > 0) {
            throw new IllegalArgumentException("A window is between 1 ms and 7 days");
        }
    }

    /** Hides the subject, which can be a phone number. */
    @Override
    public String toString() {
        return "RateLimit[" + bucket + ", " + limit + " per " + window + "]";
    }
}
