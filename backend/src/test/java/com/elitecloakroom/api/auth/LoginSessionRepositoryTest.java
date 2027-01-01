package com.elitecloakroom.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
class LoginSessionRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofDays(30));

    @Autowired private LoginSessionRepository sessions;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    private UserAccount user;

    @BeforeEach
    void createUser() {
        TestDatabase.deleteAllRows(jdbc);
        user = users.save(new UserAccount("Asha Kumar", "+919876543210", NOW));
    }

    @Test
    void storesOnlyTheHashAndFindsTheSessionByIt() throws Exception {
        InetAddress ip = InetAddress.getByName("2001:db8::1");
        LoginSession saved =
                sessions.save(session(UUID.randomUUID(), "token-1", "Mozilla/5.0", ip));

        LoginSession found = sessions.findByTokenHash(hash("token-1")).orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getUserId()).isEqualTo(user.getId());
        assertThat(found.getTokenHash()).isEqualTo(hash("token-1"));
        assertThat(found.getIp()).isEqualTo(ip);
        assertThat(found.getUserAgent()).isEqualTo("Mozilla/5.0");
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getExpiresAt()).isEqualTo(EXPIRES);
        assertThat(found.isActive(NOW)).isTrue();
        assertThat(found.isActive(EXPIRES)).isFalse();
        assertThat(found.toString()).doesNotContain("token");
        assertThat(sessions.findByTokenHash(hash("token-2"))).isEmpty();

        String column =
                jdbc.sql("select encode(token_hash, 'hex') from sessions")
                        .query(String.class)
                        .single();
        assertThat(column).hasSize(64).doesNotContain(hex("token-1"));
    }

    @Test
    void refusesADuplicateOrShortHash() {
        sessions.save(session(UUID.randomUUID(), "token-1", null, null));
        assertThatThrownBy(() -> sessions.save(session(UUID.randomUUID(), "token-1", null, null)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessions_token_hash_key");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "update sessions set token_hash ="
                                                        + " convert_to('refresh-token', 'UTF8')")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessions_token_hash_check");
        assertThatThrownBy(() -> session(UUID.randomUUID(), new byte[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesARevocationWithoutReasonOrAnUnknownReason() {
        sessions.save(session(UUID.randomUUID(), "token-1", null, null));
        assertThatThrownBy(() -> jdbc.sql("update sessions set revoked_at = now()").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessions_revoked_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "update sessions set revoked_at = now(),"
                                                        + " revoke_reason = 'BORED'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessions_revoke_reason_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "update sessions set expires_at = created_at"
                                                        + " - interval '1 second'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("sessions_expires_at_check");
    }

    @Test
    void rotatesATokenInsideItsFamily() {
        UUID family = UUID.randomUUID();
        LoginSession first = sessions.save(session(family, "token-1", null, null));
        Instant later = NOW.plus(Duration.ofMinutes(15));

        LoginSession second =
                new LoginSession(user.getId(), family, hash("token-2"), later, EXPIRES, null, null);
        sessions.save(second);
        first.replaceWith(second, later);
        sessions.save(first);

        LoginSession old = sessions.findById(first.getId()).orElseThrow();
        assertThat(old.getReplacedBy()).isEqualTo(second.getId());
        assertThat(old.getRevokeReason()).isEqualTo(RevokeReason.ROTATED);
        assertThat(old.getRevokedAt()).isEqualTo(later);
        assertThat(old.getLastUsedAt()).isEqualTo(later);
        assertThat(old.isActive(later)).isFalse();
        assertThat(sessions.findActiveByUserId(user.getId(), later))
                .extracting(LoginSession::getId)
                .containsExactly(second.getId());
        assertThatThrownBy(() -> old.replaceWith(second, later))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void revokesAWholeFamilyAndNothingElse() {
        UUID family = UUID.randomUUID();
        sessions.save(session(family, "token-1", null, null));
        sessions.save(session(family, "token-2", null, null));
        LoginSession other = sessions.save(session(UUID.randomUUID(), "token-3", null, null));

        Instant later = NOW.plusSeconds(60);
        assertThat(sessions.revokeFamily(family, RevokeReason.REUSE_DETECTED, later)).isEqualTo(2);
        assertThat(sessions.revokeFamily(family, RevokeReason.LOGOUT, later)).isZero();

        assertThat(sessions.findActiveByUserId(user.getId(), later))
                .extracting(LoginSession::getId)
                .containsExactly(other.getId());
        LoginSession revoked = sessions.findByTokenHash(hash("token-1")).orElseThrow();
        assertThat(revoked.getRevokeReason()).isEqualTo(RevokeReason.REUSE_DETECTED);
        assertThat(revoked.getRevokedAt()).isEqualTo(later);

        assertThat(sessions.revokeAllForUser(user.getId(), RevokeReason.PASSWORD_CHANGED, later))
                .isEqualTo(1);
        assertThat(sessions.findActiveByUserId(user.getId(), later)).isEmpty();
    }

    @Test
    void deletesExpiredSessions() {
        sessions.save(session(UUID.randomUUID(), "token-1", null, null));
        assertThat(sessions.deleteExpiredBefore(EXPIRES)).isZero();
        assertThat(sessions.deleteExpiredBefore(EXPIRES.plusSeconds(1))).isEqualTo(1);
        assertThat(sessions.count()).isZero();
    }

    @Test
    void goesAwayWithItsUser() {
        UUID family = UUID.randomUUID();
        LoginSession first = sessions.save(session(family, "token-1", null, null));
        LoginSession second = sessions.save(session(family, "token-2", null, null));
        first.replaceWith(second, NOW);
        sessions.save(first);

        users.deleteById(user.getId());
        assertThat(sessions.count()).isZero();
    }

    @Test
    void cleansAndCutsTheUserAgent() {
        String agent = "Agent\u0000\n" + "x".repeat(600);
        sessions.save(session(UUID.randomUUID(), "token-1", agent, null));

        String stored = sessions.findByTokenHash(hash("token-1")).orElseThrow().getUserAgent();
        assertThat(stored).startsWith("Agentx").hasSize(512).doesNotContain("\u0000", "\n");
    }

    private LoginSession session(UUID family, String token, String userAgent, InetAddress ip) {
        return new LoginSession(user.getId(), family, hash(token), NOW, EXPIRES, userAgent, ip);
    }

    private LoginSession session(UUID family, byte[] tokenHash) {
        return new LoginSession(user.getId(), family, tokenHash, NOW, EXPIRES, null, null);
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(String text) {
        return java.util.HexFormat.of().formatHex(text.getBytes(StandardCharsets.UTF_8));
    }
}
