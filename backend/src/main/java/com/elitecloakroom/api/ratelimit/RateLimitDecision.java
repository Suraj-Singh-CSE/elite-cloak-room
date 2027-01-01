package com.elitecloakroom.api.ratelimit;

import java.time.Duration;

/**
 * The answer of {@link RateLimiter}.
 *
 * @param allowed whether the call may go ahead; it was counted only if so
 * @param retryAfter zero if allowed, otherwise how long until the next call would be allowed,
 *     rounded up to whole seconds for a {@code Retry-After} header and a timer in the UI
 * @param remaining how many more calls the tightest limit allows now, after this one
 */
public record RateLimitDecision(boolean allowed, Duration retryAfter, int remaining) {}
