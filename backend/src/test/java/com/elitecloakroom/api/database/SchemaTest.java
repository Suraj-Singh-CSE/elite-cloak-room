package com.elitecloakroom.api.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.user.UserRole;
import com.elitecloakroom.api.user.UserStatus;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Hibernate checks at start that the entities match the tables; this checks the rest. */
@SpringBootTest
class SchemaTest {

    private static final List<String> TABLES = List.of("users", "sessions", "audit_events");

    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void emptyTables() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void appliedEveryMigration() {
        List<String> failed =
                jdbc.sql("select version from flyway_schema_history where not success")
                        .query(String.class)
                        .list();
        assertThat(failed).isEmpty();
        assertThat(
                        jdbc.sql("select version from flyway_schema_history where version = '1'")
                                .query(String.class)
                                .list())
                .containsExactly("1");
    }

    @Test
    void describesEveryTable() {
        for (String table : TABLES) {
            String comment =
                    jdbc.sql("select obj_description(?::regclass, 'pg_class')")
                            .param(table)
                            .query(String.class)
                            .optional()
                            .orElse(null);
            assertThat(comment).as("comment on " + table).isNotBlank();
        }
    }

    @Test
    void storesEveryTimeWithItsTimeZone() {
        List<String> columns =
                jdbc.sql(
                                "select table_name || '.' || column_name from"
                                        + " information_schema.columns where table_schema ="
                                        + " current_schema() and column_name like '%\\_at' and"
                                        + " data_type <> 'timestamp with time zone'")
                        .query(String.class)
                        .list();
        assertThat(columns).isEmpty();
    }

    static Stream<Arguments> lists() {
        return Stream.of(
                Arguments.of("users_role_check", UserRole.values()),
                Arguments.of("users_status_check", UserStatus.values()),
                Arguments.of("sessions_revoke_reason_check", RevokeReason.values()),
                Arguments.of("audit_events_type_check", AuditEventType.values()));
    }

    /** A value in Java that the database refuses, or the other way round, is found here. */
    @ParameterizedTest
    @MethodSource("lists")
    void hasTheSameListsAsTheCode(String constraint, Enum<?>[] values) {
        String definition =
                jdbc.sql("select pg_get_constraintdef(oid) from pg_constraint where conname = ?")
                        .param(constraint)
                        .query(String.class)
                        .single();
        Matcher quoted = Pattern.compile("'([A-Z_]+)'").matcher(definition);
        List<String> inDatabase = quoted.results().map(result -> result.group(1)).toList();
        assertThat(inDatabase)
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(values).map(Enum::name).toList());
    }

    /**
     * PostgreSQL puts the refused row, with its phone number, into the detail of the error. The
     * driver must leave it out, or it would reach the log.
     */
    @Test
    void keepsTheValuesOfARefusedRowOutOfTheError() {
        jdbc.sql("insert into users (full_name, phone) values ('A', '+919876543210')").update();
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                "insert into users (full_name, phone, password_hash)"
                                                        + " values (?, ?, ?)")
                                        .params("Secret Name", "+919876543211", "plain password")
                                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_password_hash_check")
                .hasStackTraceContaining("users_password_hash_check")
                .satisfies(
                        error ->
                                assertThat(stackTrace(error))
                                        .doesNotContain(
                                                "+919876543211", "plain password", "Secret"));
    }

    private static String stackTrace(Throwable error) {
        var text = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(text));
        return text.toString();
    }
}
