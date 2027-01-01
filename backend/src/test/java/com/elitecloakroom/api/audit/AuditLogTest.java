package com.elitecloakroom.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.user.UserAccount;
import com.elitecloakroom.api.user.UserAccountRepository;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
class AuditLogTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private AuditLog auditLog;
    @Autowired private AuditEventRepository events;
    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;
    @Autowired private JsonMapper jsonMapper;

    private UserAccount user;

    @BeforeEach
    void createUser() {
        TestDatabase.deleteAllRows(jdbc);
        user = users.save(new UserAccount("Asha Kumar", "+919876543210", NOW));
    }

    @Test
    void recordsAnEventAtTheTimeOfTheClock() throws Exception {
        UUID session = UUID.randomUUID();
        InetAddress ip = InetAddress.getByName("203.0.113.7");
        auditLog.record(
                AuditEventType.SESSION_REVOKED,
                user.getId(),
                ip,
                "Mozilla/5.0\n",
                Map.of("sessionId", session, "reason", RevokeReason.LOGOUT, "count", 2));

        List<AuditEvent> stored =
                events.findByUserIdOrderByCreatedAtDescIdDesc(user.getId(), Limit.of(10));
        assertThat(stored).hasSize(1);
        AuditEvent event = stored.getFirst();
        assertThat(event.getId()).isEqualTo(1L);
        assertThat(event.getType()).isEqualTo(AuditEventType.SESSION_REVOKED);
        assertThat(event.getCreatedAt()).isEqualTo(NOW);
        assertThat(event.getIp()).isEqualTo(ip);
        assertThat(event.getUserAgent()).isEqualTo("Mozilla/5.0");

        JsonNode detail = jsonMapper.readTree(event.getDetail());
        assertThat(detail.get("sessionId").asString()).isEqualTo(session.toString());
        assertThat(detail.get("reason").asString()).isEqualTo("LOGOUT");
        assertThat(detail.get("count").asInt()).isEqualTo(2);
        assertThat(
                        jdbc.sql("select jsonb_typeof(detail) from audit_events")
                                .query(String.class)
                                .single())
                .isEqualTo("object");
    }

    @Test
    void recordsAnEventWithoutUserOrDetail() {
        AuditEvent event = auditLog.record(AuditEventType.LOGIN_FAILED, null);
        assertThat(event.getUserId()).isNull();
        assertThat(event.getDetail()).isEqualTo("{}");
    }

    @Test
    void keepsTheEventWhenTheUserIsDeleted() {
        auditLog.record(AuditEventType.SIGN_UP, user.getId());
        users.deleteById(user.getId());

        assertThat(
                        jdbc.sql("select count(*) from audit_events where user_id is null")
                                .query(Long.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void refusesChangesToStoredEvents() {
        auditLog.record(AuditEventType.SIGN_UP, user.getId());
        assertThatThrownBy(() -> jdbc.sql("update audit_events set type = 'LOGOUT'").update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events rows cannot be changed");
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update audit_events set user_id = gen_random_uuid()")
                                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events rows cannot be changed");
    }

    /** The types added in part 3.0 (V3) are accepted, and their rows cannot be changed either. */
    @ParameterizedTest
    @EnumSource(
            value = AuditEventType.class,
            names = {
                "BOOKING_CREATED",
                "BOOKING_UPDATED",
                "BOOKING_QUOTED",
                "BOOKING_CONFIRMED",
                "BOOKING_STATUS_CHANGED",
                "BOOKING_CANCELLED",
                "BOOKING_EXPIRED",
                "PAYMENT_ORDER_CREATED",
                "PAYMENT_CAPTURED",
                "PAYMENT_FAILED",
                "PAYMENT_REFUNDED",
                "WEBHOOK_REJECTED",
                "ADDRESS_CREATED",
                "ADDRESS_UPDATED",
                "ADDRESS_ARCHIVED"
            })
    void acceptsBookingPaymentAndAddressEventsAndKeepsThemUnchanged(AuditEventType type) {
        AuditEvent event =
                auditLog.record(
                        type,
                        user.getId(),
                        null,
                        null,
                        Map.of("bookingId", UUID.randomUUID(), "status", "CONFIRMED"));
        assertThat(event.getType()).isEqualTo(type);
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update audit_events set detail = '{}' where id = ?")
                                        .param(event.getId())
                                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events rows cannot be changed");
        assertThatThrownBy(
                        () ->
                                jdbc.sql("update audit_events set type = 'SIGN_UP' where id = ?")
                                        .param(event.getId())
                                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events rows cannot be changed");
    }

    @Test
    void refusesAnUnknownTypeOrADetailThatIsNotAnObject() {
        assertThatThrownBy(
                        () ->
                                jdbc.sql("insert into audit_events (type) values ('HACKED')")
                                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events_type_check");
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into audit_events (type, detail)"
                                                        + " values ('LOGOUT', '[1]')")
                                        .update())
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("audit_events_detail_check");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "password",
                "newPassword",
                "refreshToken",
                "otp",
                "otpCode",
                "code",
                "pin",
                "apiKey",
                "passwordHash",
                "clientSecret",
                "cookie",
                "Reason",
                "has space",
                "a-b",
                ""
            })
    void refusesKeysThatSoundSecretOrAreNotNames(String key) {
        Map<String, Object> detail = new HashMap<>();
        detail.put(key, "x");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> auditLog.record(AuditEventType.LOGOUT, null, null, null, detail));
        assertThat(jdbc.sql("select count(*) from audit_events").query(Long.class).single())
                .isZero();
    }

    @Test
    void acceptsOrdinaryKeys() {
        auditLog.record(
                AuditEventType.LOGIN_FAILED,
                null,
                null,
                null,
                Map.of("reason", "WRONG_PASSWORD", "attempt", 3, "monkey", true));
        assertThat(jdbc.sql("select count(*) from audit_events").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    void refusesLongTextOtherValuesAndTooManyEntries() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> record(Map.of("reason", "x".repeat(201))));
        assertThatIllegalArgumentException().isThrownBy(() -> record(Map.of("reason", 1.5)));
        assertThatIllegalArgumentException().isThrownBy(() -> record(Map.of("reason", List.of())));
        Map<String, Object> many = new HashMap<>();
        for (int i = 0; i < 11; i++) {
            many.put("entry" + i, i);
        }
        assertThatIllegalArgumentException().isThrownBy(() -> record(many));
        Map<String, Object> withNull = new HashMap<>();
        withNull.put("reason", null);
        assertThatIllegalArgumentException().isThrownBy(() -> record(withNull));
    }

    private void record(Map<String, ?> detail) {
        auditLog.record(AuditEventType.LOGOUT, null, null, null, detail);
    }
}
