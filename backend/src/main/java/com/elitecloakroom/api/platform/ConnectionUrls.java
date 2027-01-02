package com.elitecloakroom.api.platform;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the single connection addresses that hosting platforms give (Render, Railway, Heroku, Neon,
 * Upstash) into the separate settings the API uses, so that the password never stays part of an
 * address:
 *
 * <ul>
 *   <li>{@code DATABASE_URL=postgres://user:password@host:5432/db} becomes a JDBC address with
 *       {@code sslmode=require} (unless the host is this computer or a private host that {@code
 *       APP_DATABASE_PLAINTEXT_HOSTS} names), and a user name and a password of their own.
 *   <li>{@code REDIS_URL=rediss://user:password@host:6379} becomes host, port, user name, password
 *       and TLS. {@code redis://} (without TLS) is then checked by the rules of {@code
 *       RedisConnectionCheck}.
 * </ul>
 *
 * <p>Messages name the variable and at most the host, never anything else of the address.
 */
public final class ConnectionUrls {

    static final String DATABASE_URL = "DATABASE_URL";
    static final String REDIS_URL = "REDIS_URL";

    /** A host name or an IPv4 address: letters, digits, dots, dashes and underscores. */
    private static final Pattern HOST_NAME = Pattern.compile("[A-Za-z0-9._-]{1,253}");

    /** The inside of [...]: an IPv6 address, possibly with a zone. */
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    private static final Set<String> SAFE_SSL_MODES = Set.of("require", "verify-ca", "verify-full");
    private static final Set<String> ALL_SSL_MODES =
            Set.of("disable", "allow", "prefer", "require", "verify-ca", "verify-full");

    private ConnectionUrls() {}

    /**
     * The settings of {@code spring.datasource.*}.
     *
     * @param jdbcUrl the JDBC address, without user name or password
     * @param username the user name, or {@code null} if the address has none
     * @param password the password, or {@code null} if the address has none
     * @param ignoredParameters names (never values) of query parameters that were not carried over
     */
    public record Database(
            String jdbcUrl, String username, String password, List<String> ignoredParameters) {

        @Override
        public String toString() {
            return "Database[jdbcUrl=" + jdbcUrl + ", username=(hidden), password=(hidden)]";
        }
    }

    /**
     * The settings of {@code spring.data.redis.*}.
     *
     * @param database the database number, or {@code null} for the default
     */
    public record Redis(
            String host,
            int port,
            String username,
            String password,
            boolean ssl,
            Integer database) {

        @Override
        public String toString() {
            return "Redis[host="
                    + host
                    + ", port="
                    + port
                    + ", ssl="
                    + ssl
                    + ", password=(hidden)]";
        }
    }

    /**
     * @param url {@code DATABASE_URL}: {@code postgres://} or {@code postgresql://}
     * @param plaintextHosts {@code APP_DATABASE_PLAINTEXT_HOSTS}, already checked
     * @throws InvalidConnectionUrlException if it cannot be used safely
     */
    public static Database database(String url, Set<String> plaintextHosts) {
        Parts parts = split(url, DATABASE_URL, List.of("postgres", "postgresql"));
        String hostName = parts.hostName();
        String name =
                decode(parts.path().startsWith("/") ? parts.path().substring(1) : "", DATABASE_URL);
        if (name.isEmpty() || name.contains("/")) {
            throw invalid(
                    DATABASE_URL
                            + " has no database name (postgres://user:password@host/database).",
                    DATABASE_URL);
        }
        if (parts.user() == null) {
            throw invalid(
                    DATABASE_URL + " has no user name (postgres://user:password@host/database).",
                    DATABASE_URL);
        }

        String sslMode = null;
        List<String> ignored = new ArrayList<>();
        for (String parameter : parts.query()) {
            int equals = parameter.indexOf('=');
            String key =
                    decode(equals < 0 ? parameter : parameter.substring(0, equals), DATABASE_URL);
            String value = equals < 0 ? "" : decode(parameter.substring(equals + 1), DATABASE_URL);
            if (key.equalsIgnoreCase("sslmode")) {
                String mode = value.strip().toLowerCase(Locale.ROOT);
                if (!ALL_SSL_MODES.contains(mode)) {
                    throw invalid(DATABASE_URL + " has an unknown sslmode.", DATABASE_URL);
                }
                sslMode = mode;
            } else if (!key.isBlank()) {
                ignored.add(key.matches("[A-Za-z0-9_.-]{1,40}") ? key : "(a parameter)");
            }
        }

        boolean mayDoWithoutTls =
                PrivateHosts.isLocal(hostName) || plaintextHosts.contains(hostName);
        if (sslMode == null) {
            sslMode = mayDoWithoutTls ? null : "require";
        } else if (!SAFE_SSL_MODES.contains(sslMode) && !mayDoWithoutTls) {
            throw new InvalidConnectionUrlException(
                    DATABASE_URL
                            + " points to "
                            + hostName
                            + " on another computer, but asks for sslmode="
                            + sslMode
                            + ", which may send data without encryption.",
                    "Remove sslmode from DATABASE_URL (sslmode=require is then used), or set it to"
                            + " require, verify-ca or verify-full. See"
                            + " docs/deployment-contract.md.");
        }

        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(parts.host());
        if (parts.port() != null) {
            jdbc.append(':').append(parts.port());
        }
        jdbc.append('/').append(URLEncoder.encode(name, StandardCharsets.UTF_8));
        if (sslMode != null) {
            jdbc.append("?sslmode=").append(sslMode);
        }
        return new Database(jdbc.toString(), parts.user(), parts.password(), List.copyOf(ignored));
    }

    /**
     * @param url {@code REDIS_URL}: {@code redis://} or {@code rediss://} (TLS)
     * @throws InvalidConnectionUrlException if it cannot be used
     */
    public static Redis redis(String url) {
        Parts parts = split(url, REDIS_URL, List.of("redis", "rediss"));
        if (!parts.query().isEmpty()) {
            throw invalid(
                    REDIS_URL + " has parameters after ?, which the API does not read.", REDIS_URL);
        }
        Integer database = null;
        String path = parts.path();
        if (!path.isEmpty() && !path.equals("/")) {
            String number = path.substring(1);
            if (!number.matches("[0-9]{1,2}")) {
                throw invalid(
                        REDIS_URL + " must end with the host and port, or with /0 to /15.",
                        REDIS_URL);
            }
            database = Integer.valueOf(number);
            if (database > 15) {
                throw invalid(
                        REDIS_URL + " must end with the host and port, or with /0 to /15.",
                        REDIS_URL);
            }
        }
        // Like Lettuce: redis://password@host is a password, redis://user:password@host both.
        String user = parts.user();
        String password = parts.password();
        if (user != null && password == null) {
            password = user;
            user = null;
        }
        if (user != null && user.isEmpty()) {
            user = null;
        }
        return new Redis(
                parts.host().startsWith("[") ? parts.hostName() : parts.host(),
                parts.port() == null ? 6379 : parts.port(),
                user,
                password,
                parts.scheme().equals("rediss"),
                database);
    }

    /**
     * @param host how the host is written in a JDBC address ({@code [::1]} with brackets)
     * @param hostName the host in lower case, without brackets, for the checks and messages
     * @param user decoded, or {@code null}
     * @param password decoded, or {@code null}
     * @param path the raw path, starting with / or empty
     */
    private record Parts(
            String scheme,
            String user,
            String password,
            String host,
            String hostName,
            Integer port,
            String path,
            List<String> query) {}

    private static Parts split(String url, String variable, List<String> schemes) {
        String text = url == null ? "" : url.strip();
        int colon = text.indexOf("://");
        String scheme = colon < 0 ? "" : text.substring(0, colon).toLowerCase(Locale.ROOT);
        if (!schemes.contains(scheme)) {
            throw invalid(
                    variable + " must start with " + String.join(":// or ", schemes) + "://.",
                    variable);
        }
        if (text.chars().anyMatch(c -> c <= ' ' || c == 127)) {
            throw invalid(variable + " contains a space or a control character.", variable);
        }
        String rest = text.substring(colon + 3);
        if (rest.indexOf('#') >= 0) {
            throw invalid(variable + " must not contain #.", variable);
        }
        int question = rest.indexOf('?');
        String query = question < 0 ? "" : rest.substring(question + 1);
        rest = question < 0 ? rest : rest.substring(0, question);
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        String path = slash < 0 ? "" : rest.substring(slash);

        // The password may contain @ (written as %40, or left as it is by some platforms).
        int at = authority.lastIndexOf('@');
        String user = null;
        String password = null;
        if (at >= 0) {
            String userInfo = authority.substring(0, at);
            authority = authority.substring(at + 1);
            int separator = userInfo.indexOf(':');
            user = decode(separator < 0 ? userInfo : userInfo.substring(0, separator), variable);
            password = separator < 0 ? null : decode(userInfo.substring(separator + 1), variable);
        }

        String host;
        String hostName;
        String portText = null;
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            String inside = end < 0 ? "" : authority.substring(1, end);
            if (!IPV6.matcher(inside).matches()) {
                throw invalid(variable + " has no valid host.", variable);
            }
            host = "[" + inside.toLowerCase(Locale.ROOT) + "]";
            hostName = inside.toLowerCase(Locale.ROOT);
            String after = authority.substring(end + 1);
            if (!after.isEmpty()) {
                if (!after.startsWith(":")) {
                    throw invalid(variable + " has no valid host.", variable);
                }
                portText = after.substring(1);
            }
        } else {
            int portColon = authority.indexOf(':');
            host = portColon < 0 ? authority : authority.substring(0, portColon);
            portText = portColon < 0 ? null : authority.substring(portColon + 1);
            if (host.contains(",")) {
                throw invalid(
                        variable + " names several hosts, which the API does not support.",
                        variable);
            }
            if (!HOST_NAME.matcher(host).matches()) {
                throw invalid(variable + " has no valid host.", variable);
            }
            host = host.toLowerCase(Locale.ROOT);
            hostName = host;
        }
        if (hostName.equals("0:0:0:0:0:0:0:1")) {
            hostName = "::1";
        }
        Integer port = null;
        if (portText != null) {
            if (!portText.matches("[0-9]{1,5}")
                    || Integer.parseInt(portText) < 1
                    || Integer.parseInt(portText) > 65535) {
                throw invalid(variable + " has no valid port for " + hostName + ".", variable);
            }
            port = Integer.valueOf(portText);
        }
        List<String> parameters = new ArrayList<>();
        for (String parameter : query.split("&")) {
            if (!parameter.isEmpty()) {
                parameters.add(parameter);
            }
        }
        return new Parts(scheme, user, password, host, hostName, port, path, parameters);
    }

    /** Percent-decoding as in a URL: %40 is @, and + stays +. */
    private static String decode(String text, String variable) {
        if (text.indexOf('%') < 0) {
            return text;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int i = 0;
        while (i < text.length()) {
            int percent = text.indexOf('%', i);
            int end = percent < 0 ? text.length() : percent;
            byte[] plain = text.substring(i, end).getBytes(StandardCharsets.UTF_8);
            bytes.write(plain, 0, plain.length);
            if (percent < 0) {
                break;
            }
            if (percent + 2 >= text.length()) {
                throw invalid(variable + " has a broken %-escape.", variable);
            }
            int high = Character.digit(text.charAt(percent + 1), 16);
            int low = Character.digit(text.charAt(percent + 2), 16);
            if (high < 0 || low < 0) {
                throw invalid(variable + " has a broken %-escape.", variable);
            }
            bytes.write(high * 16 + low);
            i = percent + 3;
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static InvalidConnectionUrlException invalid(String message, String variable) {
        String example =
                variable.equals(DATABASE_URL)
                        ? "postgresql://user:password@host:5432/database"
                        : "rediss://user:password@host:6379";
        return new InvalidConnectionUrlException(
                message,
                "Copy the address again from the platform, in the form "
                        + example
                        + ", or leave "
                        + variable
                        + " out and use the separate settings. See"
                        + " docs/deployment-contract.md.");
    }
}
