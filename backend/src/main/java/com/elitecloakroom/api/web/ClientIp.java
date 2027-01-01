package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * The address of the client, for rate limits and the audit log. The one place that decides it.
 *
 * <p>It is the address of the TCP connection, {@link HttpServletRequest#getRemoteAddr()}, and
 * nothing else: {@code X-Forwarded-For} and similar headers are ignored, because anyone can send
 * them (see docs/security.md).
 *
 * <p>TODO(proxy): when the API runs behind Cloudflare or our own proxy, every request comes from
 * the proxy. Then trust the forwarded address only from the exact addresses of that proxy (Tomcat's
 * RemoteIpValve with {@code internalProxies}, set up in one place), and change nothing here: this
 * class keeps reading getRemoteAddr(), which the valve sets.
 */
public final class ClientIp {

    /** Digits, hex, dots, colons and an IPv6 zone: never a name that would need a DNS lookup. */
    private static final Pattern LITERAL = Pattern.compile("[0-9A-Fa-f:.]{2,45}(%[\\w.-]{1,32})?");

    private static final int IPV6_PREFIX_BYTES = 8;

    private ClientIp() {}

    public static InetAddress of(HttpServletRequest request) {
        return parse(request.getRemoteAddr());
    }

    /**
     * The same, for records that may do without an address, such as a session or an audit row.
     *
     * @return the address, or {@code null} if the server does not know it
     */
    public static InetAddress ofOrNull(HttpServletRequest request) {
        try {
            return of(request);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /**
     * @throws IllegalArgumentException if the text is not an IP address
     */
    public static InetAddress parse(String address) {
        if (address == null || !LITERAL.matcher(address).matches()) {
            throw new IllegalArgumentException("The client address is not an IP address");
        }
        try {
            // A literal address is parsed without a DNS lookup.
            return InetAddress.getByName(address);
        } catch (UnknownHostException invalid) {
            throw new IllegalArgumentException("The client address is not an IP address", invalid);
        }
    }

    /**
     * The subject of a rate limit per IP. An IPv4 address counts as itself. For IPv6 only the first
     * 64 bits count, because one home or phone usually gets a whole /64 and can change the rest at
     * will. An IPv4 address written as IPv6 ({@code ::ffff:1.2.3.4}) is IPv4 already here.
     */
    public static String rateLimitSubject(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (address instanceof Inet6Address) {
            byte[] prefix = new byte[IPV6_PREFIX_BYTES];
            System.arraycopy(bytes, 0, prefix, 0, IPV6_PREFIX_BYTES);
            return "ip6:" + HexFormat.of().formatHex(prefix) + "/64";
        }
        return "ip4:" + address.getHostAddress();
    }
}
