package com.elitecloakroom.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.TestClockConfiguration;
import com.elitecloakroom.api.audit.AuditEvent;
import com.elitecloakroom.api.audit.AuditEventRepository;
import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.auth.RefreshTokenRejectedException.Reason;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.security.AccessTokens;
import com.elitecloakroom.api.security.PasswordHasher;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import com.elitecloakroom.api.user.UserRole;
import com.elitecloakroom.api.user.UserStatus;
import java.net.InetAddress;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;

@SpringBootTest
@Import(TestClockConfiguration.class)
class SessionServiceTest {

    private static final String AGENT = "Mozilla/5.0 (test)";

    @Autowired private SessionService service;
    @Autowired private LoginSessionRepository sessions;
    @Autowired private UserAccountRepository users;
    @Autowired private AuditEventRepository audit;
    @Autowired private AccessTokens accessTokens;
    @Autowired private PasswordHasher hasher;
    @Autowired private MutableClock clock;
    @Autowired private JdbcClient jdbc;

    private UserAccount user;
    private InetAddress ip;

    @BeforeEach
    void createUser() throws Exception {
        TestDatabase.deleteAllRows(jdbc);
        clock.set(TestClockConfiguration.START);
        user = new UserAccount("Asha Kumar", "+919876543210", clock.instant());
        user.changeRole(UserRole.STAFF, clock.instant());
        user = users.save(user);
        ip = InetAddress.getByName("203.0.113.7");
    }

    @Test
    void aHashOfThePasswordHasherFitsTheDatabase() {
        user.changePasswordHash(hasher.hash("Secret#123"), clock.instant());
        users.saveAndFlush(user);
        String stored =
                jdbc.sql("select password_hash from users where id = ?")
                        .param(user.getId())
                        .query(String.class)
                        .single();
        assertThat(hasher.matches("Secret#123", stored)).isTrue();
    }

    @Test
    void createStoresOnlyTheHashOfTheToken() {
        IssuedTokens tokens = service.create(user, AGENT, ip);

        assertThat(tokens.refreshToken()).matches("[A-Za-z0-9_-]{43}");
        assertThat(tokens.toString()).doesNotContain(tokens.refreshToken());
        LoginSession session = sessions.findById(tokens.sessionId()).orElseThrow();
        assertThat(session.getTokenHash()).isEqualTo(RefreshTokens.hash(tokens.refreshToken()));
        assertThat(session.getUserId()).isEqualTo(user.getId());
        assertThat(session.getUserAgent()).isEqualTo(AGENT);
        assertThat(session.getIp()).isEqualTo(ip);
        assertThat(session.getExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofDays(30)));
        assertThat(tokens.refreshExpiresAt()).isEqualTo(session.getExpiresAt());

        Jwt jwt = accessTokens.decoder().decode(tokens.accessToken().value());
        assertThat(jwt.getSubject()).isEqualTo(user.getId().toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(session.getId().toString());
        assertThat(jwt.getClaimAsString("role")).isEqualTo("STAFF");

        AuditEvent event = lastEvent();
        assertThat(event.getType()).isEqualTo(AuditEventType.LOGIN_SUCCEEDED);
        assertThat(event.getDetail()).contains(session.getId().toString());
        assertThat(event.getDetail()).doesNotContain(tokens.refreshToken());
    }

    @Test
    void createRefusesAnAccountThatMayNotLogIn() {
        user.changeStatus(UserStatus.DISABLED, clock.instant());
        UserAccount disabled = users.save(user);
        assertThatThrownBy(() -> service.create(disabled, AGENT, ip))
                .isInstanceOf(IllegalStateException.class);
        assertThat(sessions.count()).isZero();
    }

    @Test
    void rotateReplacesTheSessionWithinTheSameFamily() {
        IssuedTokens first = service.create(user, AGENT, ip);
        clock.advance(Duration.ofMinutes(14));

        IssuedTokens second = service.rotate(first.refreshToken(), "Other agent", null);

        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
        assertThat(second.sessionId()).isNotEqualTo(first.sessionId());
        LoginSession old = sessions.findById(first.sessionId()).orElseThrow();
        LoginSession next = sessions.findById(second.sessionId()).orElseThrow();
        assertThat(old.getRevokeReason()).isEqualTo(RevokeReason.ROTATED);
        assertThat(old.getRevokedAt()).isEqualTo(clock.instant());
        assertThat(old.getLastUsedAt()).isEqualTo(clock.instant());
        assertThat(old.getReplacedBy()).isEqualTo(next.getId());
        assertThat(next.getFamilyId()).isEqualTo(old.getFamilyId());
        assertThat(next.isActive(clock.instant())).isTrue();
        assertThat(next.getUserAgent()).isEqualTo("Other agent");
        assertThat(next.getExpiresAt()).as("the login keeps its end").isEqualTo(old.getExpiresAt());
        assertThat(second.refreshExpiresAt()).isEqualTo(old.getExpiresAt());

        Jwt jwt = accessTokens.decoder().decode(second.accessToken().value());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(next.getId().toString());

        // And again with the new token.
        clock.advance(Duration.ofMinutes(14));
        IssuedTokens third = service.rotate(second.refreshToken(), AGENT, ip);
        assertThat(sessions.findById(third.sessionId()).orElseThrow().getFamilyId())
                .isEqualTo(old.getFamilyId());
    }

    @Test
    void aRotatedTokenThatComesBackEndsTheWholeFamily() {
        IssuedTokens first = service.create(user, AGENT, ip);
        clock.advance(Duration.ofMinutes(1));
        IssuedTokens second = service.rotate(first.refreshToken(), AGENT, ip);
        IssuedTokens otherLogin = service.create(user, AGENT, ip);
        clock.advance(Duration.ofSeconds(6));

        assertRejected(() -> service.rotate(first.refreshToken(), AGENT, ip), Reason.REUSED);

        LoginSession next = sessions.findById(second.sessionId()).orElseThrow();
        assertThat(next.getRevokeReason()).isEqualTo(RevokeReason.REUSE_DETECTED);
        assertThat(sessions.findById(first.sessionId()).orElseThrow().getRevokeReason())
                .as("keeps its first reason")
                .isEqualTo(RevokeReason.ROTATED);
        assertRejected(() -> service.rotate(second.refreshToken(), AGENT, ip), Reason.REVOKED);
        assertThat(sessions.findById(otherLogin.sessionId()).orElseThrow().getRevokedAt())
                .as("another login of the same user")
                .isNull();

        AuditEvent event = lastEvent();
        assertThat(event.getType()).isEqualTo(AuditEventType.REFRESH_TOKEN_REUSED);
        assertThat(event.getIp()).isEqualTo(ip);
        assertThat(event.getDetail())
                .contains(first.sessionId().toString(), next.getFamilyId().toString())
                .contains("\"sessionsEnded\": 1")
                .doesNotContain(first.refreshToken(), second.refreshToken());
    }

    @Test
    void aRotatedTokenWithinTheGraceTimeIsRefusedWithoutEndingTheFamily() {
        IssuedTokens first = service.create(user, AGENT, ip);
        IssuedTokens second = service.rotate(first.refreshToken(), AGENT, ip);
        clock.advance(Duration.ofSeconds(4));

        assertRejected(() -> service.rotate(first.refreshToken(), AGENT, ip), Reason.CONCURRENT);

        assertThat(sessions.findById(second.sessionId()).orElseThrow().getRevokedAt()).isNull();
        assertThat(service.rotate(second.refreshToken(), AGENT, ip)).isNotNull();
    }

    @Test
    void ofTwoRequestsWithTheSameTokenExactlyOneWins() throws Exception {
        IssuedTokens first = service.create(user, AGENT, ip);
        int requests = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try {
            List<Future<IssuedTokens>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                Callable<IssuedTokens> refresh =
                        () -> {
                            start.await();
                            return service.rotate(first.refreshToken(), AGENT, ip);
                        };
                results.add(pool.submit(refresh));
            }
            start.countDown();

            List<IssuedTokens> winners = new ArrayList<>();
            List<Reason> losers = new ArrayList<>();
            for (Future<IssuedTokens> result : results) {
                try {
                    winners.add(result.get(30, TimeUnit.SECONDS));
                } catch (java.util.concurrent.ExecutionException failed) {
                    assertThat(failed.getCause()).isInstanceOf(RefreshTokenRejectedException.class);
                    losers.add(((RefreshTokenRejectedException) failed.getCause()).getReason());
                }
            }

            assertThat(winners).hasSize(1);
            assertThat(losers).hasSize(requests - 1).containsOnly(Reason.CONCURRENT);
            UUID familyId = sessions.findById(first.sessionId()).orElseThrow().getFamilyId();
            List<LoginSession> family =
                    sessions.findAll().stream()
                            .filter(session -> session.getFamilyId().equals(familyId))
                            .toList();
            assertThat(family).hasSize(2);
            assertThat(
                            sessions.findById(winners.getFirst().sessionId())
                                    .orElseThrow()
                                    .getRevokedAt())
                    .isNull();
            assertThat(service.rotate(winners.getFirst().refreshToken(), AGENT, ip)).isNotNull();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anExpiredTokenIsRefused() {
        IssuedTokens tokens = service.create(user, AGENT, ip);
        clock.advance(Duration.ofDays(30));
        assertRejected(() -> service.rotate(tokens.refreshToken(), AGENT, ip), Reason.EXPIRED);
        assertThat(sessions.findById(tokens.sessionId()).orElseThrow().getRevokedAt()).isNull();
    }

    @Test
    void theLoginEndsAfter30DaysHoweverOftenItIsRefreshed() {
        IssuedTokens tokens = service.create(user, AGENT, ip);
        for (int day = 0; day < 29; day++) {
            clock.advance(Duration.ofDays(1));
            tokens = service.rotate(tokens.refreshToken(), AGENT, ip);
        }
        clock.advance(Duration.ofDays(1));
        String last = tokens.refreshToken();
        assertRejected(() -> service.rotate(last, AGENT, ip), Reason.EXPIRED);
    }

    @Test
    void unknownAndMalformedTokensAreRefused() {
        service.create(user, AGENT, ip);
        assertRejected(() -> service.rotate(RefreshTokens.generate(), AGENT, ip), Reason.UNKNOWN);
        assertRejected(() -> service.rotate(null, AGENT, ip), Reason.MALFORMED);
        assertRejected(() -> service.rotate("", AGENT, ip), Reason.MALFORMED);
        assertRejected(() -> service.rotate("a".repeat(43), AGENT, ip), Reason.MALFORMED);
        assertRejected(() -> service.rotate("a".repeat(42) + "A=", AGENT, ip), Reason.MALFORMED);
        assertRejected(() -> service.rotate("x".repeat(5000), AGENT, ip), Reason.MALFORMED);
    }

    @Test
    void aLockedOrDisabledAccountLosesItsSessions() throws Exception {
        for (UserStatus status : new UserStatus[] {UserStatus.LOCKED, UserStatus.DISABLED}) {
            createUser();
            IssuedTokens tokens = service.create(user, AGENT, ip);
            setStatus(status);

            assertRejected(
                    () -> service.rotate(tokens.refreshToken(), AGENT, ip),
                    Reason.ACCOUNT_NOT_ACTIVE);
            assertThat(sessions.findById(tokens.sessionId()).orElseThrow().getRevokeReason())
                    .isEqualTo(RevokeReason.ACCOUNT_LOCKED);
            assertThat(lastEvent().getType()).isEqualTo(AuditEventType.SESSION_REVOKED);

            setStatus(UserStatus.ACTIVE);
            assertRejected(() -> service.rotate(tokens.refreshToken(), AGENT, ip), Reason.REVOKED);
        }
    }

    @Test
    void aCoolDownAfterWrongPasswordsDoesNotEndOrBlockSessions() {
        IssuedTokens tokens = service.create(user, AGENT, ip);
        lockUntil(clock.instant().plus(Duration.ofMinutes(15)));

        IssuedTokens next = service.rotate(tokens.refreshToken(), AGENT, ip);
        assertThat(sessions.findById(next.sessionId()).orElseThrow().getRevokedAt()).isNull();

        // A login method that was checked may still start a session; the login address decides.
        UserAccount coolingDown = users.findById(user.getId()).orElseThrow();
        assertThat(service.create(coolingDown, AGENT, ip)).isNotNull();
    }

    @Test
    void theRoleOfANewAccessTokenIsTheCurrentOne() {
        IssuedTokens tokens = service.create(user, AGENT, ip);
        UserAccount stored = users.findById(user.getId()).orElseThrow();
        stored.changeRole(UserRole.STUDENT, clock.instant());
        users.save(stored);

        IssuedTokens next = service.rotate(tokens.refreshToken(), AGENT, ip);
        assertThat(
                        accessTokens
                                .decoder()
                                .decode(next.accessToken().value())
                                .getClaimAsString("role"))
                .isEqualTo("STUDENT");
    }

    @Test
    void logoutEndsTheSessionAndCanBeRepeated() {
        IssuedTokens first = service.create(user, AGENT, ip);
        IssuedTokens second = service.rotate(first.refreshToken(), AGENT, ip);

        assertThat(service.logout(second.refreshToken(), AGENT, ip)).isTrue();
        assertThat(sessions.findById(second.sessionId()).orElseThrow().getRevokeReason())
                .isEqualTo(RevokeReason.LOGOUT);
        AuditEvent event = lastEvent();
        assertThat(event.getType()).isEqualTo(AuditEventType.LOGOUT);
        assertThat(event.getDetail()).contains(second.sessionId().toString());

        assertThat(service.logout(second.refreshToken(), AGENT, ip)).isFalse();
        assertThat(service.logout(first.refreshToken(), AGENT, ip)).isFalse();
        assertThat(service.logout(RefreshTokens.generate(), AGENT, ip)).isFalse();
        assertThat(service.logout(null, AGENT, ip)).isFalse();
        assertThat(service.logout("nonsense", AGENT, ip)).isFalse();
        assertRejected(() -> service.rotate(second.refreshToken(), AGENT, ip), Reason.REVOKED);
    }

    @Test
    void logoutWithAnOlderTokenOfTheLoginEndsItToo() {
        IssuedTokens first = service.create(user, AGENT, ip);
        IssuedTokens second = service.rotate(first.refreshToken(), AGENT, ip);
        assertThat(service.logout(first.refreshToken(), AGENT, ip)).isTrue();
        assertThat(sessions.findById(second.sessionId()).orElseThrow().getRevokeReason())
                .isEqualTo(RevokeReason.LOGOUT);
    }

    @Test
    void revokeEndsOneSession() {
        IssuedTokens one = service.create(user, AGENT, ip);
        IssuedTokens two = service.create(user, AGENT, ip);

        assertThat(service.revoke(one.sessionId(), RevokeReason.ADMIN)).isTrue();
        assertThat(service.revoke(one.sessionId(), RevokeReason.ADMIN)).isFalse();
        assertThat(service.revoke(UUID.randomUUID(), RevokeReason.ADMIN)).isFalse();

        assertThat(sessions.findById(one.sessionId()).orElseThrow().getRevokeReason())
                .isEqualTo(RevokeReason.ADMIN);
        assertThat(sessions.findById(two.sessionId()).orElseThrow().getRevokedAt()).isNull();
        assertThat(lastEvent().getType()).isEqualTo(AuditEventType.SESSION_REVOKED);
        assertThat(lastEvent().getDetail()).contains("ADMIN", one.sessionId().toString());
    }

    @Test
    void revokeAllForUserEndsEverySessionOfTheUser() {
        IssuedTokens one = service.create(user, AGENT, ip);
        IssuedTokens two = service.create(user, AGENT, ip);
        UserAccount other =
                users.save(new UserAccount("Ravi Shah", "+919876543211", clock.instant()));
        IssuedTokens theirs = service.create(other, AGENT, ip);

        assertThat(service.revokeAllForUser(user.getId(), RevokeReason.PASSWORD_CHANGED))
                .isEqualTo(2);
        assertThat(service.revokeAllForUser(user.getId(), RevokeReason.PASSWORD_CHANGED)).isZero();

        assertRejected(() -> service.rotate(one.refreshToken(), AGENT, ip), Reason.REVOKED);
        assertRejected(() -> service.rotate(two.refreshToken(), AGENT, ip), Reason.REVOKED);
        assertThat(service.rotate(theirs.refreshToken(), AGENT, ip)).isNotNull();
        List<AuditEvent> events =
                audit.findByUserIdOrderByCreatedAtDescIdDesc(user.getId(), Limit.of(1));
        assertThat(events.getFirst().getDetail()).contains("PASSWORD_CHANGED", "\"count\": 2");
    }

    private void lockUntil(Instant until) {
        jdbc.sql("update users set locked_until = ? where id = ?")
                .param(Timestamp.from(until))
                .param(user.getId())
                .update();
    }

    private void setStatus(UserStatus status) {
        UserAccount stored = users.findById(user.getId()).orElseThrow();
        stored.changeStatus(status, clock.instant());
        user = users.save(stored);
    }

    private AuditEvent lastEvent() {
        return audit.findByUserIdOrderByCreatedAtDescIdDesc(user.getId(), Limit.of(1)).getFirst();
    }

    private static void assertRejected(Runnable call, Reason reason) {
        assertThatThrownBy(call::run)
                .isInstanceOf(RefreshTokenRejectedException.class)
                .extracting(exception -> ((RefreshTokenRejectedException) exception).getReason())
                .isEqualTo(reason);
    }
}
