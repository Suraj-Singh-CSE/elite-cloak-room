package com.elitecloakroom.api.account;

import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.security.AuthenticatedUser;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import java.net.InetAddress;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Changing the password while logged in (D17). In this order:
 *
 * <ol>
 *   <li>The limit per user ({@code app.account.change-per-user} per {@code change-window}): every
 *       attempt counts, right or wrong, so the current password cannot be guessed with a stolen
 *       access token.
 *   <li>The login of the access token must still be open: a token that outlived its logout may not
 *       change the password.
 *   <li>The current password ({@code 409} if the account has none: it logs in with OTP only and
 *       sets a password with "Forgot password").
 *   <li>The rules of {@link PasswordPolicy}, including "not the current password".
 *   <li>The new hash is stored, every other login ends ({@code PASSWORD_CHANGED}), the login that
 *       asked stays, {@code PASSWORD_CHANGED} is audited, and {@link SecurityAlerts} is told.
 * </ol>
 */
@Service
class ChangePasswordService {

    private static final Logger log = LoggerFactory.getLogger(ChangePasswordService.class);

    private final RateLimiter rateLimiter;
    private final SessionService sessions;
    private final UserAccountRepository users;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final PasswordStore store;
    private final SecurityAlerts alerts;
    private final AccountProperties properties;

    ChangePasswordService(
            RateLimiter rateLimiter,
            SessionService sessions,
            UserAccountRepository users,
            PasswordHasher hasher,
            PasswordPolicy policy,
            PasswordStore store,
            SecurityAlerts alerts,
            AccountProperties properties) {
        this.rateLimiter = rateLimiter;
        this.sessions = sessions;
        this.users = users;
        this.hasher = hasher;
        this.policy = policy;
        this.store = store;
        this.alerts = alerts;
        this.properties = properties;
    }

    void change(
            AuthenticatedUser caller,
            String currentPassword,
            String newPassword,
            InetAddress ip,
            String userAgent) {
        RateLimitDecision limit =
                rateLimiter.check(
                        "account-password-user",
                        "user:" + caller.id(),
                        properties.changePerUser(),
                        properties.changeWindow());
        if (!limit.allowed()) {
            throw AccountException.tooManyAttempts(limit.retryAfter());
        }
        if (!sessions.isLoginOpen(caller.id(), caller.sessionId())) {
            throw AccountException.loginEnded();
        }
        UserAccount user = users.findById(caller.id()).orElseThrow(AccountException::loginEnded);
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AccountException.accountNotActive();
        }
        String currentHash = user.getPasswordHash();
        if (currentHash == null) {
            throw AccountException.noPassword();
        }
        if (!hasher.matches(currentPassword, currentHash)) {
            log.info("Password change refused: wrong current password. user={}", caller.id());
            throw AccountException.currentPasswordWrong();
        }
        Set<PasswordPolicy.Problem> problems =
                policy.checkChange(newPassword, user.getPhone(), currentHash);
        if (!problems.isEmpty()) {
            throw AccountException.passwordRejected(problems);
        }
        String newHash = hasher.hash(newPassword);
        int ended =
                store.change(caller.id(), caller.sessionId(), currentHash, newHash, ip, userAgent);
        log.info("Password changed. user={} otherSessionsEnded={}", caller.id(), ended);
        try {
            alerts.passwordChanged(caller.id(), SecurityAlerts.PasswordChange.CHANGED);
        } catch (RuntimeException failed) {
            // The password is stored; the alert is not worth a failed answer. The message of the
            // exception could hold contact details, so only its class is logged.
            log.error(
                    "Security alert failed: {}. user={}", failed.getClass().getName(), caller.id());
        }
    }
}
