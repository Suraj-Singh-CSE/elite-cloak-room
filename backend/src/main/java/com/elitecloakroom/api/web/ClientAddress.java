package com.elitecloakroom.api.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

/** The address that a request came from, for sessions and the audit log. */
public final class ClientAddress {

    /** An IPv4 or IPv6 address, never a host name: {@link InetAddress} would look that up. */
    private static final Pattern LITERAL = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    private ClientAddress() {}

    /**
     * The address of the connection. {@code X-Forwarded-For} is ignored: see docs/security.md.
     *
     * @return the address, or {@code null} if the server does not know it
     */
    public static InetAddress of(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        if (address == null || !LITERAL.matcher(address).matches()) {
            return null;
        }
        try {
            return InetAddress.getByName(address);
        } catch (UnknownHostException notAnAddress) {
            return null;
        }
    }
}
