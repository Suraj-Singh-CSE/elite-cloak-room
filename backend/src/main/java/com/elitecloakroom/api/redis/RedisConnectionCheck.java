package com.elitecloakroom.api.redis;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Refuses a Redis connection that would send OTP hashes, rate limits and the password over the
 * network without encryption. A server on this computer may do without TLS; any other needs {@code
 * SPRING_DATA_REDIS_SSL_ENABLED=true}. A password is always needed.
 *
 * <p>One exception must be asked for by name: {@code app.redis.plaintext-hosts} ({@code
 * APP_REDIS_PLAINTEXT_HOSTS}) lists the names of Redis services on a private network of the
 * platform: {@code redis} on the Docker network of deploy/staging/compose.staging.yaml (the traffic
 * never leaves the VM), or the internal host of a Render Key Value on Render's private network
 * (deploy/render/render.yaml). Only a single word is accepted there (no dot, no IP address), so a
 * host on the public internet can never be named.
 *
 * <p>{@code REDIS_URL} is not {@code SPRING_DATA_REDIS_URL}: the API reads it itself and splits it
 * into the separate settings ({@code com.elitecloakroom.api.platform.ConnectionUrls}), so this
 * check still sees the host, TLS and the password.
 *
 * <p>Messages name the hosts only, never the password.
 */
public final class RedisConnectionCheck {

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1");

    /** The name of a service on a Docker network: one DNS label, starting with a letter. */
    private static final Pattern SERVICE_NAME = Pattern.compile("[a-z][a-z0-9-]{0,62}");

    private RedisConnectionCheck() {}

    /**
     * @param url {@code spring.data.redis.url}, which must not be set
     * @param hosts every host the client connects to; empty for a Unix socket
     * @param tls whether the connection uses TLS
     * @param hasPassword whether a password is set, which it must be
     * @throws InsecureRedisException if the connection is not safe to use
     */
    public static void check(String url, List<String> hosts, boolean tls, boolean hasPassword) {
        check(url, hosts, tls, hasPassword, List.of());
    }

    /**
     * @param url {@code spring.data.redis.url}, which must not be set
     * @param hosts every host the client connects to; empty for a Unix socket
     * @param tls whether the connection uses TLS
     * @param hasPassword whether a password is set, which it must be
     * @param plaintextHosts {@code app.redis.plaintext-hosts}: names of services on a private
     *     Docker network of this server that may be reached without TLS
     * @return whether a host of {@code plaintextHosts} is reached without TLS, for a warning
     * @throws InsecureRedisException if the connection is not safe to use
     */
    public static boolean check(
            String url,
            List<String> hosts,
            boolean tls,
            boolean hasPassword,
            Collection<String> plaintextHosts) {
        Set<String> privateNames = privateNames(plaintextHosts);
        if (url != null && !url.isBlank()) {
            throw new InsecureRedisException(
                    "SPRING_DATA_REDIS_URL is set. Use REDIS_URL, or SPRING_DATA_REDIS_HOST, _PORT,"
                            + " _PASSWORD and _SSL_ENABLED instead, so the API checks each part.");
        }
        if (!hasPassword) {
            throw new InsecureRedisException(
                    "Redis has no password: SPRING_DATA_REDIS_PASSWORD is not set, and REDIS_URL"
                            + " (if used) has none. A platform's Redis without a password by default"
                            + " needs its authentication switched on.");
        }
        List<String> names =
                hosts.stream().map(RedisConnectionCheck::normalised).distinct().toList();
        if (tls || names.stream().allMatch(LOCAL_HOSTS::contains)) {
            return false;
        }
        if (names.stream()
                .allMatch(name -> LOCAL_HOSTS.contains(name) || privateNames.contains(name))) {
            return true;
        }
        throw new InsecureRedisException(
                "Redis at "
                        + String.join(", ", names)
                        + " is on another computer, but the connection does not use TLS.");
    }

    private static Set<String> privateNames(Collection<String> names) {
        if (names == null) {
            return Set.of();
        }
        List<String> cleaned =
                names.stream()
                        .map(name -> name == null ? "" : name.strip().toLowerCase(Locale.ROOT))
                        .filter(name -> !name.isEmpty())
                        .distinct()
                        .toList();
        for (String name : cleaned) {
            if (!SERVICE_NAME.matcher(name).matches() || name.equals("localhost")) {
                throw new InsecureRedisException(
                        "app.redis.plaintext-hosts may name only services of a private network"
                                + " of the platform: one word such as redis, without a dot, a port"
                                + " or an IP address.");
            }
        }
        return Set.copyOf(cleaned);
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
