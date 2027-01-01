package com.elitecloakroom.api.ratelimit;

import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.secret.Pepper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * Rate limits in Redis, with a sliding window: a call is allowed when fewer than {@code limit}
 * calls were allowed in the {@code window} before it. Each allowed call is one entry of a sorted
 * set, scored by the time of Redis; older entries are removed first. A refused call is not counted,
 * so a client that waits always gets through again.
 *
 * <p>A fixed window (one counter per hour) would allow twice the limit around the change of the
 * hour, which for "5 OTP per hour" means 10 messages within a minute. The limits here are small, so
 * keeping one entry per call costs little.
 *
 * <p>The whole check runs as one Lua script, which Redis runs without anything in between: two
 * calls at the same moment cannot both take the last place. Several limits can be checked together
 * ({@link #check(List)}); then the call is counted in all of them or in none. The time comes from
 * Redis ({@code TIME}), so several API servers agree on it.
 *
 * <p>If Redis is down, {@link com.elitecloakroom.api.redis.RedisUnavailableException} is thrown:
 * the call is refused with 503, never allowed without a check.
 */
@Service
public class RateLimiter {

    /**
     * KEYS: one sorted set per limit. ARGV[1]: a unique member for this call. Then, per key, the
     * limit and the window in milliseconds. Answers {allowed (1 or 0), retry after in ms,
     * remaining}.
     */
    static final RedisScript<List<Long>> SCRIPT =
            script(
                    """
                    local time = redis.call('TIME')
                    local now = tonumber(time[1]) * 1000000 + tonumber(time[2])
                    local wait = 0
                    local remaining = -1
                    for i, key in ipairs(KEYS) do
                      local limit = tonumber(ARGV[2 * i])
                      local window = tonumber(ARGV[2 * i + 1]) * 1000
                      redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
                      local count = redis.call('ZCARD', key)
                      if count >= limit then
                        local oldest = redis.call('ZRANGE', key, count - limit, count - limit,
                                                  'WITHSCORES')
                        local until_free = tonumber(oldest[2]) + window - now
                        if until_free > wait then wait = until_free end
                      elseif remaining < 0 or limit - count - 1 < remaining then
                        remaining = limit - count - 1
                      end
                    end
                    if wait > 0 then
                      return {0, math.ceil(wait / 1000), 0}
                    end
                    for i, key in ipairs(KEYS) do
                      redis.call('ZADD', key, now, ARGV[1])
                      redis.call('PEXPIRE', key, tonumber(ARGV[2 * i + 1]))
                    end
                    return {1, 0, remaining}
                    """);

    private final RedisCommands redis;
    private final Pepper pepper;

    public RateLimiter(RedisCommands redis, Pepper pepper) {
        this.redis = redis;
        this.pepper = pepper;
    }

    /** Checks one limit, and counts the call if it is allowed. */
    public RateLimitDecision check(String bucket, String subject, int limit, Duration window) {
        return check(List.of(new RateLimit(bucket, subject, limit, window)));
    }

    /**
     * Checks all limits at once. The call is counted in all of them, or, if one refuses, in none.
     */
    public RateLimitDecision check(List<RateLimit> limits) {
        if (limits.isEmpty()) {
            throw new IllegalArgumentException("No limit to check");
        }
        List<String> keys = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        args.add(UUID.randomUUID().toString());
        for (RateLimit limit : limits) {
            keys.add(key(limit));
            args.add(Integer.toString(limit.limit()));
            args.add(Long.toString(limit.window().toMillis()));
        }
        List<Long> answer = redis.script(SCRIPT, keys, args.toArray());
        boolean allowed = answer.get(0) == 1L;
        Duration retryAfter =
                allowed ? Duration.ZERO : Duration.ofSeconds(ceilSeconds(answer.get(1)));
        return new RateLimitDecision(allowed, retryAfter, answer.get(2).intValue());
    }

    /**
     * {@code ecr:rl:<bucket>:<window in ms>:<HMAC of the subject>}. The window is part of the key,
     * so changing it starts a new count instead of mixing two.
     */
    String key(RateLimit limit) {
        return redis.key(
                "rl",
                limit.bucket(),
                Long.toString(limit.window().toMillis()),
                pepper.hmacText(Pepper.Use.RATE_LIMIT, limit.subject()));
    }

    private static long ceilSeconds(long millis) {
        return Math.max(1, (millis + 999) / 1000);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RedisScript<List<Long>> script(String lua) {
        return (RedisScript) RedisScript.of(lua, List.class);
    }
}
