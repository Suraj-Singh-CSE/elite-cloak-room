package com.elitecloakroom.api.auth;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.auth.RefreshTokenRejectedException.Reason;
import com.elitecloakroom.api.security.AccessTokens;
import com.elitecloakroom.api.security.AuthProperties;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Login sessions: one refresh token each, stored as a hash.
 *
 * <ul>
 *   <li><b>Rotation.</b> Every refresh ends the session of the token ({@code ROTATED}) and starts a
 *       new one in the same family, with a new token. The end of the login stays the same: a login
 *       lasts {@code app.auth.refresh-token-lifetime} (30 days), however often it is refreshed.
 *   <li><b>Reuse.</b> A token that was rotated before is treated as stolen: the whole family is
 *       ended ({@code REUSE_DETECTED}), so neither the thief nor the user can go on without logging
 *       in again, and {@code REFRESH_TOKEN_REUSED} is written to the audit log.
 *   <li><b>At the same time.</b> The row of a token is locked while it is rotated, so of two
 *       requests with the same token exactly one wins. The other comes within {@code
 *       app.auth.refresh-reuse-grace} (5 seconds) of the rotation and is refused without ending the
 *       family, which would log out the winner, too.
 *   <li><b>Accounts.</b> A refresh is refused when the account is not {@code ACTIVE}; a {@code
 *       LOCKED} or {@code DISABLED} account also loses the family. {@code locked_until} (the
 *       cool-down after wrong passwords) is ignored here: it only stops new password logins, which
 *       the login addresses check. Otherwise anyone who types wrong passwords for a phone number
 *       could log its owner out of the devices they are already logged in on.
 * </ul>
 */
@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    private final LoginSessionRepository sessions;
    private final UserAccountRepository users;
    private final AccessTokens accessTokens;
    private final AuditLog auditLog;
    private final AuthProperties properties;
    private final Clock clock;

    SessionService(
            LoginSessionRepository sessions,
            UserAccountRepository users,
            AccessTokens accessTokens,
            AuditLog auditLog,
            AuthProperties properties,
            Clock clock) {
        this.sessions = sessions;
        this.users = users;
        this.accessTokens = accessTokens;
        this.auditLog = auditLog;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Starts a login, after the password or the OTP was checked. Writes {@code LOGIN_SUCCEEDED}.
     *
     * @param userAgent the User-Agent header, or {@code null}
     * @param ip the address of the client, or {@code null}
     * @throws IllegalStateException if the account is not {@code ACTIVE}. A cool-down ({@code
     *     locked_until}) is for the login address to check, for the method it applies to
     */
    @Transactional
    public IssuedTokens create(UserAccount user, String userAgent, InetAddress ip) {
        return create(user, userAgent, ip, null);
    }

    /**
     * The same, and writes how the person logged in as {@code method} in {@code LOGIN_SUCCEEDED}.
     *
     * @param method how the person proved who they are, or {@code null} if not known
     * @throws IllegalStateException if the account is not {@code ACTIVE}
     */
    @Transactional
    public IssuedTokens create(
            UserAccount user, String userAgent, InetAddress ip, LoginMethod method) {
        Objects.requireNonNull(user, "user");
        Instant now = clock.instant();
        if (!isActive(user)) {
            throw new IllegalStateException("The account may not log in");
        }
        String token = RefreshTokens.generate();
        LoginSession session =
                sessions.save(
                        new LoginSession(
                                user.getId(),
                                UUID.randomUUID(),
                                RefreshTokens.hash(token),
                                now,
                                now.plus(properties.refreshTokenLifetime()),
                                userAgent,
                                ip));
        auditLog.record(
                AuditEventType.LOGIN_SUCCEEDED,
                user.getId(),
                ip,
                userAgent,
                method == null
                        ? Map.of("sessionId", session.getId())
                        : Map.of("sessionId", session.getId(), "method", method));
        return issue(user, session, token);
    }

    /**
     * Swaps a refresh token for a new one and a new access token.
     *
     * @throws RefreshTokenRejectedException for any token that is not accepted. Changes made
     *     before, such as ending a family, are kept.
     */
    @Transactional(noRollbackFor = RefreshTokenRejectedException.class)
    public IssuedTokens rotate(String refreshToken, String userAgent, InetAddress ip) {
        if (!RefreshTokens.isWellFormed(refreshToken)) {
            throw new RefreshTokenRejectedException(Reason.MALFORMED);
        }
        Instant now = clock.instant();
        LoginSession current =
                sessions.findByTokenHashForUpdate(RefreshTokens.hash(refreshToken))
                        .orElseThrow(() -> new RefreshTokenRejectedException(Reason.UNKNOWN));

        if (current.getRevokedAt() != null) {
            throw refuseEnded(current, now, userAgent, ip);
        }
        if (!current.isActive(now)) {
            throw new RefreshTokenRejectedException(Reason.EXPIRED);
        }
        Optional<UserAccount> found = users.findById(current.getUserId());
        if (found.isEmpty() || !isActive(found.get())) {
            if (found.isPresent()) {
                endFamily(current, RevokeReason.ACCOUNT_LOCKED, userAgent, ip);
            }
            throw new RefreshTokenRejectedException(Reason.ACCOUNT_NOT_ACTIVE);
        }
        UserAccount user = found.get();

        String token = RefreshTokens.generate();
        LoginSession next =
                sessions.save(
                        new LoginSession(
                                user.getId(),
                                current.getFamilyId(),
                                RefreshTokens.hash(token),
                                now,
                                current.getExpiresAt(),
                                userAgent,
                                ip));
        // Hibernate inserts the new row before it updates the old one, which points to it.
        current.replaceWith(next, now);
        return issue(user, next, token);
    }

    /**
     * Logs out the session of a refresh token: ends its family, which holds the one session of that
     * login that is still open. Writes {@code LOGOUT}. Does nothing for a token that is unknown,
     * malformed or already ended, so it can be repeated.
     *
     * @return whether a session was ended
     */
    @Transactional
    public boolean logout(String refreshToken, String userAgent, InetAddress ip) {
        if (!RefreshTokens.isWellFormed(refreshToken)) {
            return false;
        }
        Optional<LoginSession> session =
                sessions.findByTokenHashForUpdate(RefreshTokens.hash(refreshToken));
        if (session.isEmpty()) {
            return false;
        }
        LoginSession found = session.get();
        int ended =
                sessions.revokeFamily(found.getFamilyId(), RevokeReason.LOGOUT, clock.instant());
        if (ended > 0) {
            auditLog.record(
                    AuditEventType.LOGOUT,
                    found.getUserId(),
                    ip,
                    userAgent,
                    Map.of("sessionId", found.getId()));
        }
        return ended > 0;
    }

    /**
     * Ends one session, for example from the list of devices. Writes {@code SESSION_REVOKED}.
     *
     * @return whether it was still open
     */
    @Transactional
    public boolean revoke(UUID sessionId, RevokeReason reason) {
        Objects.requireNonNull(reason, "reason");
        Optional<LoginSession> found = sessions.findById(sessionId);
        if (found.isEmpty() || found.get().getRevokedAt() != null) {
            return false;
        }
        LoginSession session = found.get();
        session.revoke(reason, clock.instant());
        auditLog.record(
                AuditEventType.SESSION_REVOKED,
                session.getUserId(),
                null,
                null,
                Map.of("sessionId", session.getId(), "reason", reason));
        return true;
    }

    /**
     * Ends every open session of a user, for example after a password change or "log out
     * everywhere". Writes {@code SESSION_REVOKED} if there were any.
     *
     * @return how many sessions were ended
     */
    @Transactional
    public int revokeAllForUser(UUID userId, RevokeReason reason) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(reason, "reason");
        int ended = sessions.revokeAllForUser(userId, reason, clock.instant());
        if (ended > 0) {
            auditLog.record(
                    AuditEventType.SESSION_REVOKED,
                    userId,
                    null,
                    null,
                    Map.of("reason", reason, "count", ended));
        }
        return ended;
    }

    /**
     * Ends every open session of a user except the login of {@code keepSessionId}, for a password
     * change: the device that changed it stays logged in. The whole family of that session is kept,
     * because the session of an access token may have been rotated since the token was issued; its
     * open successor is in the same family. Writes {@code SESSION_REVOKED} if any were ended.
     *
     * @return how many sessions were ended
     * @throws IllegalStateException if the login of {@code keepSessionId} is not open any more: the
     *     access token outlived its session (logout, or a password change elsewhere)
     */
    @Transactional
    public int revokeOthersForUser(UUID userId, UUID keepSessionId, RevokeReason reason) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(keepSessionId, "keepSessionId");
        Objects.requireNonNull(reason, "reason");
        Instant now = clock.instant();
        UUID family =
                sessions.findById(keepSessionId)
                        .filter(session -> session.getUserId().equals(userId))
                        .map(LoginSession::getFamilyId)
                        .orElseThrow(() -> new IllegalStateException("Unknown session"));
        if (!hasOpenSession(userId, family, now)) {
            throw new IllegalStateException("The login has ended");
        }
        int ended = sessions.revokeAllForUserExceptFamily(userId, family, reason, now);
        if (ended > 0) {
            auditLog.record(
                    AuditEventType.SESSION_REVOKED,
                    userId,
                    null,
                    null,
                    Map.of("reason", reason, "count", ended, "keptFamilyId", family));
        }
        return ended;
    }

    /** Whether the login (family) of a session still has an open session. */
    @Transactional(readOnly = true)
    public boolean isLoginOpen(UUID userId, UUID sessionId) {
        Instant now = clock.instant();
        return sessions.findById(sessionId)
                .filter(session -> session.getUserId().equals(userId))
                .map(session -> hasOpenSession(userId, session.getFamilyId(), now))
                .orElse(false);
    }

    private boolean hasOpenSession(UUID userId, UUID family, Instant now) {
        return sessions.findActiveByUserId(userId, now).stream()
                .anyMatch(session -> session.getFamilyId().equals(family));
    }

    /** {@code ACTIVE}. {@code locked_until} does not count: see the class comment. */
    private static boolean isActive(UserAccount user) {
        return user.getStatus() == UserStatus.ACTIVE;
    }

    private RefreshTokenRejectedException refuseEnded(
            LoginSession session, Instant now, String userAgent, InetAddress ip) {
        if (session.getRevokeReason() != RevokeReason.ROTATED) {
            return new RefreshTokenRejectedException(Reason.REVOKED);
        }
        Instant graceEnds = session.getRevokedAt().plus(properties.refreshReuseGrace());
        if (now.isBefore(graceEnds)) {
            return new RefreshTokenRejectedException(Reason.CONCURRENT);
        }
        int ended = sessions.revokeFamily(session.getFamilyId(), RevokeReason.REUSE_DETECTED, now);
        auditLog.record(
                AuditEventType.REFRESH_TOKEN_REUSED,
                session.getUserId(),
                ip,
                userAgent,
                Map.of(
                        "sessionId",
                        session.getId(),
                        "familyId",
                        session.getFamilyId(),
                        "sessionsEnded",
                        ended));
        log.warn(
                "A rotated refresh token was used again; its family is ended. user={} family={}",
                session.getUserId(),
                session.getFamilyId());
        return new RefreshTokenRejectedException(Reason.REUSED);
    }

    private void endFamily(
            LoginSession session, RevokeReason reason, String userAgent, InetAddress ip) {
        int ended = sessions.revokeFamily(session.getFamilyId(), reason, clock.instant());
        if (ended > 0) {
            auditLog.record(
                    AuditEventType.SESSION_REVOKED,
                    session.getUserId(),
                    ip,
                    userAgent,
                    Map.of("familyId", session.getFamilyId(), "reason", reason, "count", ended));
        }
    }

    private IssuedTokens issue(UserAccount user, LoginSession session, String refreshToken) {
        return new IssuedTokens(
                accessTokens.issue(user.getId(), session.getId(), user.getRole()),
                refreshToken,
                session.getId(),
                session.getExpiresAt());
    }
}
