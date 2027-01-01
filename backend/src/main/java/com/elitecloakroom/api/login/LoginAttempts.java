package com.elitecloakroom.api.login;

import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.UserAccount;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counts wrong passwords and keeps the cool-down of password login.
 *
 * <p><b>Accounts</b> ({@code users.failed_login_count} and {@code locked_until}): each change reads
 * the row with {@code SELECT ... FOR UPDATE} and writes it in the same transaction, so wrong
 * passwords sent at the same moment are counted one after the other, exactly. The wrong password
 * that reaches {@code app.login.max-failed-passwords} (5) sets {@code locked_until} to now plus
 * {@code lock-duration} (15 minutes). While it is in the future nothing is counted. After it, the
 * next wrong password counts as the first again. A right password or code sets both back with
 * {@link UserAccount#clearLoginFailures}, on the account read with {@code FOR UPDATE} too. Every
 * write also raises {@code version}, so a copy of the account that was read before cannot overwrite
 * them.
 *
 * <p><b>Phones and emails without an account</b> get the same behaviour from Redis, so the lock
 * answer does not reveal whether an account exists: a count that Redis forgets after {@code
 * unknown-failure-memory} (7 days) and a lock key that expires after {@code lock-duration}. The
 * keys hold an HMAC of the identifier, never the identifier.
 *
 * <p>{@code locked_until} stops only new password logins. It never stops a refresh or OTP login:
 * see docs/decisions.md.
 */
@Component
class LoginAttempts {

    /**
     * KEYS[1]: the count, KEYS[2]: the lock. ARGV: the most failures, the lock and the memory in
     * ms. Counts one wrong password; at the most, deletes the count and sets the lock. Answers the
     * lock in ms, or 0 if there is none.
     */
    static final RedisScript<Long> UNKNOWN_FAILURE =
            RedisScript.of(
                    """
                    local locked = redis.call('PTTL', KEYS[2])
                    if locked > 0 then return locked end
                    local count = redis.call('INCR', KEYS[1])
                    if count >= tonumber(ARGV[1]) then
                      redis.call('DEL', KEYS[1])
                      redis.call('SET', KEYS[2], '1', 'PX', tonumber(ARGV[2]))
                      return tonumber(ARGV[2])
                    end
                    redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[3]))
                    return 0
                    """,
                    Long.class);

    /**
     * After a wrong password.
     *
     * @param failedLogins the count after this one
     * @param lockedUntil when password login opens again, or {@code null}
     * @param lockedNow this wrong password started the cool-down
     * @param wasLocked the cool-down had already started (by another request): nothing was counted
     */
    record Failure(int failedLogins, Instant lockedUntil, boolean lockedNow, boolean wasLocked) {}

    private record Row(int failedLogins, Instant lockedUntil) {}

    private final JdbcClient jdbc;
    private final EntityManager entityManager;
    private final RedisCommands redis;
    private final Pepper pepper;
    private final LoginProperties properties;

    LoginAttempts(
            JdbcClient jdbc,
            EntityManager entityManager,
            RedisCommands redis,
            Pepper pepper,
            LoginProperties properties) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.redis = redis;
        this.pepper = pepper;
        this.properties = properties;
    }

    /**
     * Counts a wrong password for an account, and starts the cool-down at the most.
     *
     * @return empty if the account no longer exists
     */
    @Transactional
    public Optional<Failure> recordFailure(UUID userId, Instant now) {
        Optional<Row> locked = lockRow(userId);
        if (locked.isEmpty()) {
            return Optional.empty();
        }
        Row row = locked.get();
        if (isLocked(row.lockedUntil(), now)) {
            return Optional.of(new Failure(row.failedLogins(), row.lockedUntil(), false, true));
        }
        // After a cool-down that has run out, this is the first wrong password again.
        int count = row.lockedUntil() != null ? 1 : row.failedLogins() + 1;
        Instant lockedUntil =
                count >= properties.maxFailedPasswords()
                        ? now.plus(properties.lockDuration())
                        : null;
        jdbc.sql(
                        """
                        UPDATE users
                           SET failed_login_count = :count,
                               locked_until = :lockedUntil,
                               version = version + 1,
                               updated_at = GREATEST(:now, created_at)
                         WHERE id = :id
                        """)
                .param("count", count)
                .param("lockedUntil", timestamp(lockedUntil), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("now", timestamp(now))
                .param("id", userId)
                .update();
        return Optional.of(new Failure(count, lockedUntil, lockedUntil != null, false));
    }

    /**
     * After a right password: sets the count and the cool-down back, unless a cool-down started in
     * the meantime (a wrong password sent at the same moment reached the most).
     *
     * @return when the cool-down ends if one is running (nothing was changed), else empty
     */
    @Transactional
    public Optional<Instant> resetAfterPassword(UUID userId, Instant now) {
        UserAccount user = lockAccount(userId);
        if (user == null) {
            return Optional.empty();
        }
        if (isLocked(user.getLockedUntil(), now)) {
            return Optional.of(user.getLockedUntil());
        }
        clearIfNeeded(user, now);
        return Optional.empty();
    }

    /**
     * After a right OTP code: sets the count and the cool-down back, also while it runs. OTP login
     * is the way out of a password cool-down.
     */
    @Transactional
    public void resetAfterOtp(UUID userId, Instant now) {
        UserAccount user = lockAccount(userId);
        if (user != null) {
            clearIfNeeded(user, now);
        }
    }

    /**
     * Replaces the hash of a password with a stronger one of the same password, if it is still the
     * hash that was checked. Not a password change: {@code password_changed_at} stays.
     *
     * @return whether it was replaced
     */
    @Transactional
    public boolean replaceHash(UUID userId, String checkedHash, String newHash, Instant now) {
        return jdbc.sql(
                                """
                                UPDATE users
                                   SET password_hash = :newHash,
                                       version = version + 1,
                                       updated_at = GREATEST(:now, created_at)
                                 WHERE id = :id AND password_hash = :checkedHash
                                """)
                        .param("newHash", newHash)
                        .param("now", timestamp(now))
                        .param("id", userId)
                        .param("checkedHash", checkedHash)
                        .update()
                == 1;
    }

    /** How long the "lock" of a phone or email without an account still runs; zero if none. */
    public Duration unknownLockRemaining(String identifier) {
        Long millis =
                redis.call(
                        () ->
                                redis.template()
                                        .getExpire(
                                                unknownKey("lock", identifier),
                                                TimeUnit.MILLISECONDS));
        return millis == null || millis <= 0 ? Duration.ZERO : Duration.ofMillis(millis);
    }

    /**
     * Counts a wrong password for a phone or email without an account.
     *
     * @return how long its "lock" runs, if this failure started it or one was running; else zero
     */
    public Duration recordUnknownFailure(String identifier) {
        Long millis =
                redis.script(
                        UNKNOWN_FAILURE,
                        List.of(unknownKey("count", identifier), unknownKey("lock", identifier)),
                        Integer.toString(properties.maxFailedPasswords()),
                        Long.toString(properties.lockDuration().toMillis()),
                        Long.toString(properties.unknownFailureMemory().toMillis()));
        return millis == null || millis <= 0 ? Duration.ZERO : Duration.ofMillis(millis);
    }

    static boolean isLocked(Instant lockedUntil, Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    private Optional<Row> lockRow(UUID userId) {
        return jdbc.sql(
                        "SELECT failed_login_count, locked_until FROM users WHERE id = :id FOR UPDATE")
                .param("id", userId)
                .query(
                        (rs, rowNum) -> {
                            OffsetDateTime until =
                                    rs.getObject("locked_until", OffsetDateTime.class);
                            return new Row(
                                    rs.getInt("failed_login_count"),
                                    until == null ? null : until.toInstant());
                        })
                .optional();
    }

    /** The account, read with {@code SELECT ... FOR UPDATE}; {@code null} if it is gone. */
    private UserAccount lockAccount(UUID userId) {
        return entityManager.find(UserAccount.class, userId, LockModeType.PESSIMISTIC_WRITE);
    }

    /**
     * {@link UserAccount#clearLoginFailures}, only when there is something to clear, so a login
     * does not change the row (and its {@code version}) for nothing. Written when the transaction
     * ends.
     */
    private static void clearIfNeeded(UserAccount user, Instant now) {
        if (user.getFailedLoginCount() != 0 || user.getLockedUntil() != null) {
            user.clearLoginFailures(now);
        }
    }

    /** {@code ecr:login:unknown:<count|lock>:<HMAC of the identifier>}. */
    private String unknownKey(String kind, String identifier) {
        return redis.key(
                "login",
                "unknown",
                kind,
                pepper.hmacText(Pepper.Use.RATE_LIMIT, "login-unknown", identifier));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
