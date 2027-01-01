package com.elitecloakroom.api.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * The cookie that holds the refresh token on the website:
 *
 * <pre>__Secure-ecr_refresh=…; Path=/api/v1/auth; Max-Age=…; Secure; HttpOnly; SameSite=Strict
 * </pre>
 *
 * <ul>
 *   <li>{@code HttpOnly}: scripts cannot read it, so a script that gets into a page cannot steal
 *       it.
 *   <li>{@code Secure} and the {@code __Secure-} prefix: only over HTTPS, and a browser refuses a
 *       cookie of this name that is not {@code Secure}. {@code __Host-} would be stronger, but it
 *       requires {@code Path=/}, and then every request to the API would carry the token.
 *   <li>{@code SameSite=Strict}: not sent with requests that another website starts.
 *   <li>{@code Path=/api/v1/auth}: sent only to refresh, logout and the login addresses, never to
 *       the rest of the API. Every address there has the Origin check against CSRF.
 *   <li>No {@code Domain}: only the host of the API gets it, not its subdomains.
 * </ul>
 */
public final class RefreshCookie {

    public static final String NAME = "__Secure-ecr_refresh";
    public static final String PATH = "/api/v1/auth";

    private RefreshCookie() {}

    /** Sets the cookie with a token that is valid for {@code maxAge}. */
    public static void set(HttpServletResponse response, String token, Duration maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(token, maxAge).toString());
    }

    /** Tells the browser to delete the cookie. */
    public static void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build("", Duration.ZERO).toString());
    }

    /**
     * The token from the request. {@code null} if there is no cookie, or more than one: a second
     * cookie of the same name can only come from someone who wants the browser to use their token
     * (for example from a subdomain), so neither is used.
     */
    public static String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        List<Cookie> matching =
                Arrays.stream(cookies).filter(cookie -> NAME.equals(cookie.getName())).toList();
        return matching.size() == 1 ? matching.getFirst().getValue() : null;
    }

    private static ResponseCookie build(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .path(PATH)
                .maxAge(maxAge)
                .secure(true)
                .httpOnly(true)
                .sameSite("Strict")
                .build();
    }
}
