package com.elitecloakroom.api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.TestDatabase;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The notification toggles of D7, in {@code users}. */
@SpringBootTest
class NotificationPreferencesTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void emptyTables() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void aNewAccountGetsReceiptsByEmailAndNothingElse() {
        UserAccount asha = users.save(new UserAccount("Asha", "+919876543210", NOW));
        assertThat(users.findById(asha.getId()).orElseThrow().getNotificationPreferences())
                .isEqualTo(new NotificationPreferences(false, true, false, false));
        assertThat(asha.getPreferencesUpdatedAt()).isNull();

        // The defaults of the database are the same, for a row written without them.
        jdbc.sql("insert into users (full_name, phone) values ('Ravi', '+919876543211')").update();
        Map<String, Object> row =
                jdbc.sql(
                                "select whatsapp_updates, email_receipts, sms_reminders,"
                                        + " offers_and_referrals, preferences_updated_at from users"
                                        + " where phone = '+919876543211'")
                        .query()
                        .singleRow();
        assertThat(row)
                .containsEntry("whatsapp_updates", false)
                .containsEntry("email_receipts", true)
                .containsEntry("sms_reminders", false)
                .containsEntry("offers_and_referrals", false)
                .containsEntry("preferences_updated_at", null);
    }

    @Test
    void storesAChangeAndWhenItWasMade() {
        UserAccount asha = users.save(new UserAccount("Asha", "+919876543210", NOW));
        Instant later = NOW.plusSeconds(3600);
        UserAccount stored = users.findById(asha.getId()).orElseThrow();
        NotificationPreferences wanted = new NotificationPreferences(true, false, true, true);
        assertThat(stored.changePreferences(wanted, later)).isTrue();
        users.save(stored);

        UserAccount reloaded = users.findById(asha.getId()).orElseThrow();
        assertThat(reloaded.getNotificationPreferences()).isEqualTo(wanted);
        assertThat(reloaded.wantsWhatsappUpdates()).isTrue();
        assertThat(reloaded.getPreferencesUpdatedAt()).isEqualTo(later);
        assertThat(reloaded.getUpdatedAt()).isEqualTo(later);

        // The same values again change nothing, not even the times.
        assertThat(reloaded.changePreferences(wanted, later.plusSeconds(60))).isFalse();
        assertThat(reloaded.getPreferencesUpdatedAt()).isEqualTo(later);
    }

    @Test
    void theTimeOfAChangeCannotBeBeforeTheAccount() {
        users.save(new UserAccount("Asha", "+919876543210", NOW));
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "update users set preferences_updated_at ="
                                                        + " created_at - interval '1 second'")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_preferences_updated_at_check");
    }
}
