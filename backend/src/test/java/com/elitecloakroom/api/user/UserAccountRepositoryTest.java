package com.elitecloakroom.api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.TestDatabase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@SpringBootTest
class UserAccountRepositoryTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00.123456Z");
    private static final String BCRYPT =
            "{bcrypt}$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    @Autowired private UserAccountRepository users;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void emptyTables() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void storesAndFindsAUser() {
        UserAccount saved = users.save(new UserAccount("Asha Kumar", "+919876543210", NOW));

        UserAccount found = users.findByPhone("+919876543210").orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId()).isNotNull();
        assertThat(found.getFullName()).isEqualTo("Asha Kumar");
        assertThat(found.getRole()).isEqualTo(UserRole.STUDENT);
        assertThat(found.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(found.getFailedLoginCount()).isZero();
        assertThat(found.hasPassword()).isFalse();
        assertThat(found.getPhoneVerifiedAt()).isNull();
        // Microseconds, the precision of timestamptz, survive the round trip in UTC.
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getUpdatedAt()).isEqualTo(NOW);
        assertThat(users.existsByPhone("+919876543210")).isTrue();
        assertThat(users.existsByPhone("+919876543211")).isFalse();
        assertThat(found.toString()).doesNotContain("+91", "Asha");
    }

    @Test
    void makesRandomIds() {
        UserAccount first = new UserAccount("A", "+919876543210", NOW);
        UserAccount second = new UserAccount("B", "+919876543211", NOW);
        assertThat(first.getId().version()).isEqualTo(4);
        assertThat(first.getId()).isNotEqualTo(second.getId());
    }

    @Test
    void refusesADuplicatePhone() {
        users.save(new UserAccount("Asha Kumar", "+919876543210", NOW));
        assertThatThrownBy(() -> users.save(new UserAccount("Other", "+919876543210", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_phone_key");
    }

    @Test
    void treatsEmailsWithoutRegardToCase() {
        UserAccount asha = new UserAccount("Asha Kumar", "+919876543210", NOW);
        asha.changeEmail("Asha.Kumar@Example.in", NOW);
        users.save(asha);

        assertThat(users.findByEmail("asha.kumar@example.IN")).get().isEqualTo(asha);
        assertThat(users.existsByEmail("ASHA.KUMAR@EXAMPLE.IN")).isTrue();

        UserAccount other = new UserAccount("Other", "+919876543211", NOW);
        other.changeEmail("asha.kumar@example.in", NOW);
        assertThatThrownBy(() -> users.save(other))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_lower_key");
    }

    @Test
    void allowsManyUsersWithoutEmail() {
        users.save(new UserAccount("A", "+919876543210", NOW));
        users.save(new UserAccount("B", "+919876543211", NOW));
        assertThat(users.count()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"9876543210", "+09876543210", "+91 98765 43210", "+1234567", ""})
    void refusesAPhoneThatIsNotE164(String phone) {
        assertThatThrownBy(() -> users.save(new UserAccount("A", phone, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_phone_check");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " Asha", "Asha "})
    void refusesAnEmptyOrUntrimmedName(String name) {
        assertThatThrownBy(() -> users.save(new UserAccount(name, "+919876543210", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_full_name_check");
    }

    @ParameterizedTest
    @ValueSource(strings = {"correct horse battery staple", "$2a", "{noop}secret", "$argon2i$x"})
    void refusesAPasswordThatIsNotHashed(String value) {
        UserAccount user = new UserAccount("A", "+919876543210", NOW);
        user.changePasswordHash(value, NOW);
        assertThatThrownBy(() -> users.save(user))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_password_hash_check");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                BCRYPT,
                "$2b$12$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy",
                "{argon2@SpringSecurity_v5_8}$argon2id$v=19$m=16384,t=2,p=1$c29tZXNhbHQ$aGFzaA"
            })
    void storesAPasswordHash(String hash) {
        UserAccount user = new UserAccount("A", "+919876543210", NOW);
        Instant later = NOW.plus(1, ChronoUnit.HOURS);
        user.changePasswordHash(hash, later);
        users.save(user);

        UserAccount found = users.findById(user.getId()).orElseThrow();
        assertThat(found.getPasswordHash()).isEqualTo(hash);
        assertThat(found.getPasswordChangedAt()).isEqualTo(later);
        assertThat(found.getUpdatedAt()).isEqualTo(later);
    }

    @Test
    void refusesAStatusOrRoleThatDoesNotExist() {
        users.save(new UserAccount("A", "+919876543210", NOW));
        assertThatThrownBy(() -> jdbc.sql("update users set status = 'BANNED'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_status_check");
        assertThatThrownBy(() -> jdbc.sql("update users set role = 'ROOT'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_role_check");
        assertThatThrownBy(() -> jdbc.sql("update users set failed_login_count = -1").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_failed_login_count_check");
    }

    @Test
    void storesStatusRoleAndVerification() {
        UserAccount user = new UserAccount("A", "+919876543210", NOW);
        user.markPhoneVerified(NOW);
        user.changeEmail("a@example.in", NOW);
        user.markEmailVerified(NOW);
        user.changeRole(UserRole.STAFF, NOW);
        user.changeStatus(UserStatus.LOCKED, NOW);
        users.save(user);

        UserAccount found = users.findById(user.getId()).orElseThrow();
        assertThat(found.getPhoneVerifiedAt()).isEqualTo(NOW);
        assertThat(found.getEmailVerifiedAt()).isEqualTo(NOW);
        assertThat(found.getRole()).isEqualTo(UserRole.STAFF);
        assertThat(found.getStatus()).isEqualTo(UserStatus.LOCKED);

        found.changeEmail("new@example.in", NOW);
        assertThat(found.getEmailVerifiedAt()).isNull();
    }

    @Test
    void refusesAVerifiedEmailWithoutAnEmail() {
        UserAccount user = users.save(new UserAccount("A", "+919876543210", NOW));
        assertThatThrownBy(() -> user.markEmailVerified(NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> jdbc.sql("update users set email_verified_at = now()").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_verified_at_check");
    }

    @Test
    void refusesAnUpdateOfAnOldCopy() {
        UserAccount saved = users.save(new UserAccount("A", "+919876543210", NOW));
        UserAccount first = users.findById(saved.getId()).orElseThrow();
        UserAccount second = users.findById(saved.getId()).orElseThrow();

        first.changeFullName("First", NOW);
        users.save(first);
        second.changeFullName("Second", NOW);
        assertThatThrownBy(() -> users.save(second))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(users.findById(saved.getId()).orElseThrow().getFullName()).isEqualTo("First");
    }
}
