package com.elitecloakroom.api.auth;

import com.elitecloakroom.api.security.AccessTokens.AccessToken;
import java.time.Instant;
import java.util.UUID;

/**
 * The tokens of a new or rotated session. The refresh token goes only into the cookie, never into a
 * response body or the log.
 *
 * @param accessToken for the {@code Authorization} header, valid for 15 minutes
 * @param refreshToken for the cookie
 * @param sessionId the session that the refresh token belongs to
 * @param refreshExpiresAt when the session ends, for the {@code Max-Age} of the cookie
 */
public record IssuedTokens(
        AccessToken accessToken, String refreshToken, UUID sessionId, Instant refreshExpiresAt) {

    /** Without the tokens. */
    @Override
    public String toString() {
        return "IssuedTokens[sessionId="
                + sessionId
                + ", refreshExpiresAt="
                + refreshExpiresAt
                + "]";
    }
}
