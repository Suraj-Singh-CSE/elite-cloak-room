package com.elitecloakroom.api.security;

import com.elitecloakroom.api.user.UserRole;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Who sent a request, from a valid access token. Get it in a controller with
 * {@code @AuthenticationPrincipal AuthenticatedUser user}.
 *
 * <p>The role is the role when the token was issued, at most 15 minutes ago. A rule that must react
 * to a change at once reads the account from the database.
 *
 * @param id the user ({@code sub})
 * @param sessionId the login session that the token belongs to ({@code sid})
 * @param role the role of the user ({@code role})
 */
public record AuthenticatedUser(UUID id, UUID sessionId, UserRole role) implements Serializable {

    public AuthenticatedUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(role, "role");
    }
}
