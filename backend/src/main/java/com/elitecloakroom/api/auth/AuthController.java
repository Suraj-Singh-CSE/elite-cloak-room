package com.elitecloakroom.api.auth;

import com.elitecloakroom.api.web.ClientAddress;
import com.elitecloakroom.api.web.ProblemWriter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Refresh and logout for the website. Both read the refresh token from its cookie only. Spring
 * Security lets them through without an access token, after {@code OriginCheckFilter} has checked
 * that the request comes from the website (CSRF, see docs/security.md).
 */
@RestController
@Tag(name = "Login")
public class AuthController {

    public static final String REFRESH = RefreshCookie.PATH + "/refresh";
    public static final String LOGOUT = RefreshCookie.PATH + "/logout";

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final SessionService sessions;
    private final ProblemWriter problemWriter;
    private final Clock clock;

    AuthController(SessionService sessions, ProblemWriter problemWriter, Clock clock) {
        this.sessions = sessions;
        this.problemWriter = problemWriter;
        this.clock = clock;
    }

    /**
     * @param accessToken for the {@code Authorization: Bearer} header
     * @param expiresIn seconds until the access token runs out
     */
    public record AccessTokenResponse(String accessToken, long expiresIn) {

        /** Without the token. */
        @Override
        public String toString() {
            return "AccessTokenResponse[expiresIn=" + expiresIn + "]";
        }
    }

    @Operation(
            summary = "New access token",
            description =
                    "Swaps the refresh token in the cookie for a new one (in the cookie) and a new"
                            + " access token. Needs the Origin header of the website.")
    @PostMapping(path = REFRESH, produces = MediaType.APPLICATION_JSON_VALUE)
    public AccessTokenResponse refresh(HttpServletRequest request, HttpServletResponse response) {
        IssuedTokens tokens =
                sessions.rotate(
                        RefreshCookie.read(request),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        ClientAddress.of(request));
        RefreshCookie.set(
                response,
                tokens.refreshToken(),
                Duration.between(clock.instant(), tokens.refreshExpiresAt()));
        return new AccessTokenResponse(
                tokens.accessToken().value(), tokens.accessToken().lifetime().toSeconds());
    }

    @Operation(
            summary = "Log out",
            description =
                    "Ends the session of the refresh token in the cookie and deletes the cookie."
                            + " Answers 204 also when there was nothing to end.")
    @PostMapping(LOGOUT)
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.logout(
                RefreshCookie.read(request),
                request.getHeader(HttpHeaders.USER_AGENT),
                ClientAddress.of(request));
        RefreshCookie.clear(response);
        return ResponseEntity.noContent().build();
    }

    /**
     * The same answer for every reason. The cookie is left alone: if another tab has just rotated
     * the token, deleting the cookie would delete the new token of that tab.
     */
    @ExceptionHandler
    void refused(
            RefreshTokenRejectedException exception,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        log.info("Refresh refused: {}", exception.getReason());
        problemWriter.write(request, response, HttpStatus.UNAUTHORIZED);
    }
}
