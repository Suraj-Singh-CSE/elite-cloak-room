package com.elitecloakroom.api.login;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.auth.IssuedTokens;
import com.elitecloakroom.api.auth.LoginMethod;
import com.elitecloakroom.api.auth.SessionService;
import com.elitecloakroom.api.login.LoginRefusedException.Kind;
import com.elitecloakroom.api.ratelimit.RateLimit;
import com.elitecloakroom.api.ratelimit.RateLimitDecision;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserStatus;
import com.elitecloakroom.api.web.ClientIp;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Login with a phone number or email and a password.
 *
 * <ul>
 *   <li><b>Limits first:</b> {@code app.login.password-per-ip} (20) per client address and {@code
 *       password-per-identifier} (10) per phone or email in {@code rate-limit-window} (15 minutes),
 *       right or wrong, with or without an account. Nothing else happens when they refuse.
 *   <li><b>One answer for every failure:</b> an unknown phone or email, an account without a
 *       password, a wrong password and an account that is {@code LOCKED} or {@code DISABLED} all
 *       get {@link Kind#WRONG_CREDENTIALS}. The password is always compared with a hash (a dummy
 *       one without an account or password), so the time of the answer does not tell them apart.
 *   <li><b>Cool-down:</b> see {@link LoginAttempts}. While it runs, the password is not checked and
 *       nothing is counted; the answer is {@link Kind#PASSWORD_LOGIN_LOCKED} with {@code
 *       Retry-After}, which suggests OTP login. Identifiers without an account get the same
 *       cool-down from Redis, so the answer does not reveal an account.
 * </ul>
 */
@Service
public class PasswordLoginService {

    /** Why a password login failed: for the audit log and the server log, never the client. */
    enum FailureReason {
        UNKNOWN_ACCOUNT,
        NO_PASSWORD,
        WRONG_PASSWORD,
        NOT_ACTIVE,
        LOCKED
    }

    private static final Logger log = LoggerFactory.getLogger(PasswordLoginService.class);

    private final UserAccountRepository users;
    private final PasswordHasher passwordHasher;
    private final LoginAttempts attempts;
    private final RateLimiter rateLimiter;
    private final SessionService sessions;
    private final AuditLog auditLog;
    private final LoginProperties properties;
    private final Clock clock;

    PasswordLoginService(
            UserAccountRepository users,
            PasswordHasher passwordHasher,
            LoginAttempts attempts,
            RateLimiter rateLimiter,
            SessionService sessions,
            AuditLog auditLog,
            LoginProperties properties,
            Clock clock) {
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.attempts = attempts;
        this.rateLimiter = rateLimiter;
        this.sessions = sessions;
        this.auditLog = auditLog;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @param identifier a phone number or an email address, as typed
     * @param userAgent the User-Agent header, or {@code null}
     * @param ip the address of the client
     * @throws LoginRefusedException for every refusal
     */
    public IssuedTokens login(
            String identifier, String password, String userAgent, InetAddress ip) {
        Objects.requireNonNull(ip, "ip");
        LoginIdentifier id = LoginIdentifier.parse(identifier);

        RateLimitDecision limit =
                rateLimiter.check(
                        List.of(
                                new RateLimit(
                                        "login-password-ip",
                                        ClientIp.rateLimitSubject(ip),
                                        properties.passwordPerIp(),
                                        properties.rateLimitWindow()),
                                new RateLimit(
                                        "login-password-id",
                                        id.subject(),
                                        properties.passwordPerIdentifier(),
                                        properties.rateLimitWindow())));
        if (!limit.allowed()) {
            throw refused(Kind.RATE_LIMITED, limit.retryAfter(), null);
        }

        Optional<UserAccount> found =
                id.phone() != null
                        ? users.findByPhone(id.phone().e164())
                        : users.findByEmail(id.email());
        Instant now = clock.instant();

        // A running cool-down: the password is not even checked, and nothing is counted.
        Duration locked =
                found.map(user -> remaining(user.getLockedUntil(), now))
                        .orElseGet(() -> attempts.unknownLockRemaining(id.subject()));
        if (!locked.isZero()) {
            audit(found, FailureReason.LOCKED, userAgent, ip, null);
            throw refused(Kind.PASSWORD_LOGIN_LOCKED, locked, FailureReason.LOCKED);
        }

        String hash = found.map(UserAccount::getPasswordHash).orElse(null);
        // Always compared, with a dummy hash when there is none, so the time is the same.
        boolean right = passwordHasher.matches(password, hash);

        if (!right) {
            throw wrongPassword(found, id, hash == null, now, userAgent, ip);
        }
        UserAccount user = found.orElseThrow();
        if (user.getStatus() != UserStatus.ACTIVE) {
            audit(found, FailureReason.NOT_ACTIVE, userAgent, ip, null);
            throw refused(Kind.WRONG_CREDENTIALS, Duration.ZERO, FailureReason.NOT_ACTIVE);
        }
        Optional<Instant> lockedMeanwhile = attempts.resetAfterPassword(user.getId(), now);
        if (lockedMeanwhile.isPresent()) {
            audit(found, FailureReason.LOCKED, userAgent, ip, null);
            throw refused(
                    Kind.PASSWORD_LOGIN_LOCKED,
                    remaining(lockedMeanwhile.get(), now),
                    FailureReason.LOCKED);
        }
        if (passwordHasher.needsRehash(hash)) {
            attempts.replaceHash(user.getId(), hash, passwordHasher.hash(password), now);
        }
        return sessions.create(user, userAgent, ip, LoginMethod.PASSWORD);
    }

    private LoginRefusedException wrongPassword(
            Optional<UserAccount> found,
            LoginIdentifier id,
            boolean noHash,
            Instant now,
            String userAgent,
            InetAddress ip) {
        if (found.isEmpty()) {
            Duration lock = attempts.recordUnknownFailure(id.subject());
            audit(found, FailureReason.UNKNOWN_ACCOUNT, userAgent, ip, null);
            return lock.isZero()
                    ? refused(Kind.WRONG_CREDENTIALS, Duration.ZERO, FailureReason.UNKNOWN_ACCOUNT)
                    : refused(Kind.PASSWORD_LOGIN_LOCKED, lock, FailureReason.UNKNOWN_ACCOUNT);
        }
        UUID userId = found.get().getId();
        FailureReason reason = noHash ? FailureReason.NO_PASSWORD : FailureReason.WRONG_PASSWORD;
        Optional<LoginAttempts.Failure> counted = attempts.recordFailure(userId, now);
        if (counted.isEmpty()) {
            // The account was deleted in the meantime.
            audit(Optional.empty(), reason, userAgent, ip, null);
            return refused(Kind.WRONG_CREDENTIALS, Duration.ZERO, reason);
        }
        LoginAttempts.Failure failure = counted.get();
        if (failure.wasLocked()) {
            // Another wrong password started the cool-down while this one was compared.
            audit(found, FailureReason.LOCKED, userAgent, ip, null);
            return refused(
                    Kind.PASSWORD_LOGIN_LOCKED,
                    remaining(failure.lockedUntil(), now),
                    FailureReason.LOCKED);
        }
        audit(found, reason, userAgent, ip, failure.failedLogins());
        if (failure.lockedNow()) {
            auditLog.record(
                    AuditEventType.ACCOUNT_LOCKED,
                    userId,
                    ip,
                    userAgent,
                    Map.of(
                            "method",
                            LoginMethod.PASSWORD,
                            "failedLogins",
                            failure.failedLogins(),
                            "lockSeconds",
                            properties.lockDuration().toSeconds()));
            log.warn("Password login paused after too many wrong passwords. user={}", userId);
            return refused(Kind.PASSWORD_LOGIN_LOCKED, properties.lockDuration(), reason);
        }
        return refused(Kind.WRONG_CREDENTIALS, Duration.ZERO, reason);
    }

    private void audit(
            Optional<UserAccount> user,
            FailureReason reason,
            String userAgent,
            InetAddress ip,
            Integer failedLogins) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("method", LoginMethod.PASSWORD);
        detail.put("reason", reason);
        if (failedLogins != null) {
            detail.put("failedLogins", failedLogins);
        }
        auditLog.record(
                AuditEventType.LOGIN_FAILED,
                user.map(UserAccount::getId).orElse(null),
                ip,
                userAgent,
                detail);
    }

    private static LoginRefusedException refused(
            Kind kind, Duration retryAfter, FailureReason reason) {
        if (reason != null) {
            log.info("Password login refused: {}", reason);
        }
        return new LoginRefusedException(kind, roundUp(retryAfter));
    }

    /** Until {@code lockedUntil}; zero if it is not in the future. */
    private static Duration remaining(Instant lockedUntil, Instant now) {
        return LoginAttempts.isLocked(lockedUntil, now)
                ? Duration.between(now, lockedUntil)
                : Duration.ZERO;
    }

    /** Whole seconds, at least one, for {@code Retry-After}; zero stays zero. */
    static Duration roundUp(Duration duration) {
        if (duration.isZero() || duration.isNegative()) {
            return Duration.ZERO;
        }
        long millis = duration.toMillis();
        return Duration.ofSeconds(Math.max(1, (millis + 999) / 1000));
    }
}
