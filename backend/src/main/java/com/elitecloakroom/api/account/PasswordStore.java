package com.elitecloakroom.api.account;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a new password hash, in one transaction with what must happen with it: the wrong tries and
 * the cool-down are forgotten, sessions are ended, and {@code PASSWORD_CHANGED} is written. Hashing
 * happens before, outside the transaction, so no database connection waits for Argon2.
 */
@Service
class PasswordStore {

    private final UserAccountRepository users;
    private final SessionService sessions;
    private final AuditLog auditLog;
    private final Clock clock;

    PasswordStore(
            UserAccountRepository users, SessionService sessions, AuditLog auditLog, Clock clock) {
        this.users = users;
        this.sessions = sessions;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /**
     * A change by the logged-in user: every other login ends, the login of {@code keepSessionId}
     * stays.
     *
     * @param checkedHash the hash that the current password was checked against; if the stored one
     *     is different now, another request changed the password in the meantime
     * @return how many sessions were ended
     */
    @Transactional
    public int change(
            UUID userId,
            UUID keepSessionId,
            String checkedHash,
            String newHash,
            InetAddress ip,
            String userAgent) {
        UserAccount user = activeUser(userId);
        if (!Objects.equals(user.getPasswordHash(), checkedHash)) {
            throw AccountException.passwordChangedMeanwhile();
        }
        Instant now = clock.instant();
        user.changePasswordHash(newHash, now);
        user.clearLoginFailures(now);
        int ended;
        try {
            ended =
                    sessions.revokeOthersForUser(
                            userId, keepSessionId, RevokeReason.PASSWORD_CHANGED);
        } catch (IllegalStateException loginEnded) {
            // Rolls back the new password too.
            throw AccountException.loginEnded();
        }
        auditLog.record(
                AuditEventType.PASSWORD_CHANGED,
                userId,
                ip,
                userAgent,
                Map.of("method", "change", "sessionId", keepSessionId, "sessionsEnded", ended));
        return ended;
    }

    /**
     * A reset with a checked OTP: every login ends, and the cool-down after wrong passwords ends
     * too, which is the way out of it.
     *
     * @return how many sessions were ended
     */
    @Transactional
    public int reset(UUID userId, String newHash, InetAddress ip, String userAgent) {
        UserAccount user = activeUser(userId);
        Instant now = clock.instant();
        user.changePasswordHash(newHash, now);
        user.clearLoginFailures(now);
        int ended = sessions.revokeAllForUser(userId, RevokeReason.PASSWORD_CHANGED);
        auditLog.record(
                AuditEventType.PASSWORD_CHANGED,
                userId,
                ip,
                userAgent,
                Map.of("method", "reset", "sessionsEnded", ended));
        return ended;
    }

    private UserAccount activeUser(UUID userId) {
        UserAccount user = users.findById(userId).orElseThrow(AccountException::loginEnded);
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AccountException.accountNotActive();
        }
        return user;
    }
}
