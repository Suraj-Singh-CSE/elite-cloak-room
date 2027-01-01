package com.elitecloakroom.api.redis;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses a Redis connection that would send OTP hashes, rate limits and the password over the
 * network without encryption. A server on this computer may do without TLS; any other needs {@code
 * SPRING_DATA_REDIS_SSL_ENABLED=true}. A password is always needed.
 *
 * <p>Messages name the hosts only, never the password.
 */
public final class RedisConnectionCheck {

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1");

    private RedisConnectionCheck() {}

    /**
     * @param url {@code spring.data.redis.url}, which must not be set
     * @param hosts every host the client connects to; empty for a Unix socket
     * @param tls whether the connection uses TLS
     * @param hasPassword whether a password is set, which it must be
     * @throws InsecureRedisException if the connection is not safe to use
     */
    public static void check(String url, List<String> hosts, boolean tls, boolean hasPassword) {
        if (url != null && !url.isBlank()) {
            throw new InsecureRedisException(
                    "SPRING_DATA_REDIS_URL is set. Use SPRING_DATA_REDIS_HOST, _PORT, _PASSWORD and"
                            + " _SSL_ENABLED instead, so the password is not part of an address.");
        }
        if (!hasPassword) {
            throw new InsecureRedisException("SPRING_DATA_REDIS_PASSWORD is not set.");
        }
        List<String> names =
                hosts.stream().map(RedisConnectionCheck::normalised).distinct().toList();
        if (tls || names.stream().allMatch(LOCAL_HOSTS::contains)) {
            return;
        }
        throw new InsecureRedisException(
                "Redis at "
                        + String.join(", ", names)
                        + " is on another computer, but the connection does not use TLS.");
    }

    private static String normalised(String host) {
        String name = host == null ? "" : host.strip().toLowerCase(Locale.ROOT);
        if (name.startsWith("[") && name.endsWith("]")) {
            name = name.substring(1, name.length() - 1);
        }
        if (name.equals("0:0:0:0:0:0:0:1")) {
            name = "::1";
        }
        return name.isEmpty() ? "(empty host)" : name;
    }
}
