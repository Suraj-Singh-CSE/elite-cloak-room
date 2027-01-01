package com.elitecloakroom.api.database;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses a connection to another computer that is not encrypted. A PostgreSQL address is accepted
 * when every host is this computer, or when it has {@code sslmode=require}, {@code verify-ca} or
 * {@code verify-full} in its query. Only the query of the address counts.
 *
 * <p>Messages name the hosts only, never the rest of the address, which can hold a password.
 */
public final class DatabaseUrlCheck {

    private static final String PREFIX = "jdbc:postgresql:";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1");
    private static final Set<String> SAFE_MODES = Set.of("require", "verify-ca", "verify-full");

    private DatabaseUrlCheck() {}

    /**
     * @throws InsecureDatabaseUrlException if the address is not safe to use
     */
    public static void check(String url) {
        if (url == null || !url.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            throw new InsecureDatabaseUrlException(
                    "The database address is not a PostgreSQL JDBC address (jdbc:postgresql:…).");
        }
        String rest = url.substring(PREFIX.length());
        int query = rest.indexOf('?');
        String path = query < 0 ? rest : rest.substring(0, query);
        List<String> hosts = hosts(path);
        if (hosts.stream().allMatch(LOCAL_HOSTS::contains)) {
            return;
        }
        String mode = query < 0 ? null : sslMode(rest.substring(query + 1));
        if (mode == null || !SAFE_MODES.contains(mode)) {
            throw new InsecureDatabaseUrlException(
                    "The database at "
                            + String.join(", ", hosts)
                            + " is on another computer, but its address does not ask for an"
                            + " encrypted connection.");
        }
    }

    /** The hosts of {@code //host1:port,host2/db}; none means this computer. */
    private static List<String> hosts(String path) {
        List<String> hosts = new ArrayList<>();
        if (!path.startsWith("//")) {
            hosts.add("localhost");
            return hosts;
        }
        String authority = path.substring(2);
        int slash = authority.indexOf('/');
        if (slash >= 0) {
            authority = authority.substring(0, slash);
        }
        // pgjdbc has no user@host form, but a pasted address may; never keep what is before @.
        authority = authority.substring(authority.lastIndexOf('@') + 1);
        for (String host : authority.split(",", -1)) {
            String name;
            if (host.startsWith("[")) {
                int end = host.indexOf(']');
                name = end < 0 ? host.substring(1) : host.substring(1, end);
            } else {
                int colon = host.indexOf(':');
                name = colon < 0 ? host : host.substring(0, colon);
            }
            hosts.add(name.isEmpty() ? "localhost" : name.toLowerCase(Locale.ROOT));
        }
        return hosts;
    }

    /** The last {@code sslmode} of the query, in lower case, or {@code null}. */
    private static String sslMode(String query) {
        String mode = null;
        for (String parameter : query.split("&")) {
            int equals = parameter.indexOf('=');
            String name = equals < 0 ? parameter : parameter.substring(0, equals);
            if (decode(name).equalsIgnoreCase("sslmode")) {
                mode =
                        equals < 0
                                ? ""
                                : decode(parameter.substring(equals + 1)).toLowerCase(Locale.ROOT);
            }
        }
        return mode;
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8).strip();
        } catch (IllegalArgumentException invalid) {
            return text;
        }
    }
}
