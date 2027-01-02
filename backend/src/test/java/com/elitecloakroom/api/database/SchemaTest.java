package com.elitecloakroom.api.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.address.AddressKind;
import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.auth.RevokeReason;
import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingPlan;
import com.elitecloakroom.api.booking.BookingStatus;
import com.elitecloakroom.api.booking.ChargeKind;
import com.elitecloakroom.api.booking.ChargeLineKind;
import com.elitecloakroom.api.booking.ChargeStatus;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.booking.StatusActor;
import com.elitecloakroom.api.booking.VisitKind;
import com.elitecloakroom.api.booking.VisitStatus;
import com.elitecloakroom.api.payment.PaymentMethod;
import com.elitecloakroom.api.payment.PaymentProvider;
import com.elitecloakroom.api.payment.PaymentStatus;
import com.elitecloakroom.api.payment.WebhookOutcome;
import com.elitecloakroom.api.support.IssueCategory;
import com.elitecloakroom.api.support.IssueStatus;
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

    private static final List<String> TABLES =
            List.of(
                    "users",
                    "sessions",
                    "audit_events",
                    "addresses",
                    "bookings",
                    "booking_items",
                    "booking_price_lines",
                    "visits",
                    "visit_slot_counters",
                    "payments",
                    "payment_webhook_events",
                    "booking_status_events",
                    "visit_handover_codes",
                    "booking_charges",
                    "booking_charge_lines",
                    "support_issues",
                    "receipt_counters",
                    "receipts",
                    "receipt_lines");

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
                        jdbc.sql(
                                        "select version from flyway_schema_history where success"
                                                + " and version is not null order by installed_rank")
                                .query(String.class)
                                .list())
                .containsExactly("1", "2", "3", "4");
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

    /** Every important column of the booking tables says what it holds. */
    @Test
    void describesTheImportantColumns() {
        List<String> columns =
                List.of(
                        "addresses.user_id",
                        "addresses.is_default",
                        "addresses.archived_at",
                        "bookings.reference",
                        "bookings.user_id",
                        "bookings.status",
                        "bookings.total_paise",
                        "bookings.settings_version",
                        "booking_items.unit_price_paise",
                        "booking_price_lines.amount_paise",
                        "visits.visit_date",
                        "visits.address_kind",
                        "visit_slot_counters.reserved",
                        "payments.provider_order_id",
                        "payments.status",
                        "payment_webhook_events.provider_event_id",
                        "payment_webhook_events.payload_sha256",
                        "payments.charge_id",
                        "booking_status_events.from_status",
                        "booking_status_events.actor",
                        "booking_status_events.note",
                        "visit_handover_codes.code_hash",
                        "visit_handover_codes.code_ciphertext",
                        "visit_handover_codes.failed_attempts",
                        "booking_charges.status",
                        "booking_charges.amount_paise",
                        "booking_charges.return_date",
                        "users.email_receipts",
                        "users.sms_reminders",
                        "users.offers_and_referrals",
                        "users.preferences_updated_at",
                        "support_issues.reference",
                        "support_issues.user_id",
                        "support_issues.booking_id",
                        "receipt_counters.last_number",
                        "receipts.number",
                        "receipts.payer_name",
                        "receipts.financial_year");
        for (String column : columns) {
            String[] parts = column.split("\\.");
            String comment =
                    jdbc.sql(
                                    "select col_description(?::regclass, (select attnum from"
                                            + " pg_attribute where attrelid = ?::regclass and"
                                            + " attname = ?))")
                            .params(parts[0], parts[0], parts[1])
                            .query(String.class)
                            .optional()
                            .orElse(null);
            assertThat(comment).as("comment on " + column).isNotBlank();
        }
    }

    /** Money is whole paise in bigint everywhere, never a number with decimals. */
    @Test
    void storesMoneyAsWholePaise() {
        List<String> columns =
                jdbc.sql(
                                "select table_name || '.' || column_name from"
                                        + " information_schema.columns where table_schema ="
                                        + " current_schema() and column_name like '%\\_paise'"
                                        + " and data_type <> 'bigint'")
                        .query(String.class)
                        .list();
        assertThat(columns).isEmpty();
    }

    static Stream<Arguments> lists() {
        return Stream.of(
                Arguments.of("users_role_check", UserRole.values()),
                Arguments.of("users_status_check", UserStatus.values()),
                Arguments.of("sessions_revoke_reason_check", RevokeReason.values()),
                Arguments.of("audit_events_type_check", AuditEventType.values()),
                Arguments.of("addresses_kind_check", AddressKind.values()),
                Arguments.of("visits_address_kind_check", AddressKind.values()),
                Arguments.of("bookings_plan_check", BookingPlan.values()),
                Arguments.of("bookings_status_check", BookingStatus.values()),
                Arguments.of("booking_items_source_check", BookingItemSource.values()),
                Arguments.of("booking_price_lines_kind_check", PriceLineKind.values()),
                Arguments.of("visits_kind_check", VisitKind.values()),
                Arguments.of("visits_status_check", VisitStatus.values()),
                Arguments.of("visit_slot_counters_kind_check", VisitKind.values()),
                Arguments.of("payments_provider_check", PaymentProvider.values()),
                Arguments.of("payments_status_check", PaymentStatus.values()),
                Arguments.of("payments_method_check", PaymentMethod.values()),
                Arguments.of("payment_webhook_events_provider_check", PaymentProvider.values()),
                Arguments.of("payment_webhook_events_outcome_check", WebhookOutcome.values()),
                Arguments.of("booking_status_events_from_status_check", BookingStatus.values()),
                Arguments.of("booking_status_events_to_status_check", BookingStatus.values()),
                Arguments.of("booking_status_events_actor_check", StatusActor.values()),
                Arguments.of("booking_charges_kind_check", ChargeKind.values()),
                Arguments.of("booking_charges_status_check", ChargeStatus.values()),
                Arguments.of("booking_charge_lines_kind_check", ChargeLineKind.values()),
                Arguments.of("support_issues_category_check", IssueCategory.values()),
                Arguments.of("support_issues_status_check", IssueStatus.values()),
                Arguments.of("receipts_payment_method_check", PaymentMethod.values()));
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

    /** The database's table of status changes is the one of {@link BookingStatus}. */
    @Test
    void hasTheSameStatusChangesAsTheCode() {
        String definition =
                jdbc.sql("select pg_get_constraintdef(oid) from pg_constraint where conname = ?")
                        .param("booking_status_events_transition_check")
                        .query(String.class)
                        .single();
        List<String> inDatabase =
                Pattern.compile("'([A-Z_]+>[A-Z_]+)'")
                        .matcher(definition)
                        .results()
                        .map(result -> result.group(1))
                        .toList();
        List<String> inCode =
                Arrays.stream(BookingStatus.values())
                        .flatMap(from -> from.next().stream().map(to -> from + ">" + to))
                        .toList();
        assertThat(inDatabase).containsExactlyInAnyOrderElementsOf(inCode);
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
