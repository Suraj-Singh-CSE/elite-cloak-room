package com.elitecloakroom.api.platform;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Names of services on a private network of the platform that may be reached without TLS, such as
 * {@code redis} on the Docker network of deploy/staging/compose.staging.yaml or {@code red-abc123}
 * on Render's private network. Only a single word is accepted (no dot, no port, no IP address), so
 * a host on the public internet can never be named. See docs/deployment-contract.md.
 */
public final class PrivateHosts {

    /** One DNS label, starting with a letter. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,62}");

    private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1", "::1");

    private PrivateHosts() {}

    /**
     * @param names the configured names; blank entries are ignored
     * @param setting the name of the setting, for the message
     * @return the names in lower case
     * @throws IllegalArgumentException if a name is not a single word; the message holds no value
     */
    public static Set<String> parse(Collection<String> names, String setting) {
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
            if (!NAME.matcher(name).matches() || name.equals("localhost")) {
                throw new IllegalArgumentException(
                        setting
                                + " may name only services of a private network of the platform:"
                                + " one word such as redis, without a dot, a port or an IP"
                                + " address.");
            }
        }
        return Set.copyOf(cleaned);
    }

    /** Whether the host is this computer: localhost, 127.0.0.1 or ::1. */
    public static boolean isLocal(String host) {
        return LOCAL.contains(host);
    }
}
