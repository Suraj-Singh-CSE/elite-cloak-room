package com.elitecloakroom.api.redis;

import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * The way to Redis for OTP codes and rate limits. Every key gets the prefix {@code
 * app.redis.key-prefix} ({@code ecr:}), so the tests can use their own keys and delete only those.
 * Every failure of Redis becomes {@link RedisUnavailableException}, so a caller cannot skip a check
 * by mistake when Redis is down.
 */
@Component
public class RedisCommands {

    private final StringRedisTemplate redis;
    private final String prefix;

    RedisCommands(StringRedisTemplate redis, @Value("${app.redis.key-prefix:ecr:}") String prefix) {
        if (!prefix.matches("[a-z][a-z0-9-]{0,19}:")) {
            throw new IllegalArgumentException(
                    "app.redis.key-prefix must be a short lower-case name followed by ':'");
        }
        this.redis = redis;
        this.prefix = prefix;
    }

    /** The full key: the prefix, then the parts separated by {@code :}. */
    public String key(String... parts) {
        return prefix + String.join(":", parts);
    }

    /** Runs a Lua script, which Redis runs as one step. */
    public <T> T script(RedisScript<T> script, List<String> keys, Object... args) {
        return call(() -> redis.execute(script, keys, args));
    }

    /** Runs anything else on the template, with the same failure handling. */
    public <T> T call(Supplier<T> command) {
        try {
            return command.get();
        } catch (DataAccessException | io.lettuce.core.RedisException failure) {
            throw new RedisUnavailableException(failure);
        }
    }

    /** The template itself, for use inside {@link #call}, never outside it. */
    public StringRedisTemplate template() {
        return redis;
    }
}
