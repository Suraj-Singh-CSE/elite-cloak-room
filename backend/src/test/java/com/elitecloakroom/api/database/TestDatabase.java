package com.elitecloakroom.api.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The PostgreSQL database of the tests. Every Spring test gets it through {@link
 * TestDatabaseContextCustomizerFactory}, before any other setting, so a {@code
 * SPRING_DATASOURCE_URL} of your own computer is never used by a test.
 *
 * <ul>
 *   <li>By default, Testcontainers starts the image of compose.yaml in Docker, once for all tests.
 *       Docker stops it when the tests end.
 *   <li>If {@code TEST_DATABASE_URL} is set, that database is used instead, with {@code
 *       TEST_DATABASE_USERNAME} and {@code TEST_DATABASE_PASSWORD}. This is for computers without
 *       Docker. The tests delete all rows, so the name of the database must end with {@code _test}.
 * </ul>
 */
public final class TestDatabase {

    /** The same image as compose.yaml. Change both together. */
    static final String IMAGE = "postgres:19.0-trixie";

    static final String URL = "TEST_DATABASE_URL";

    private static final String NAME_SUFFIX = "_test";

    private static Map<String, Object> properties;

    private TestDatabase() {}

    static synchronized Map<String, Object> properties() {
        if (properties == null) {
            String url = System.getenv(URL);
            properties = url == null || url.isBlank() ? startContainer() : fromEnvironment(url);
        }
        return properties;
    }

    /** Deletes every row of every table, after checking that this is a database for tests. */
    public static void deleteAllRows(JdbcClient jdbc) {
        String name = jdbc.sql("select current_database()").query(String.class).single();
        assertThat(name).as("name of the test database").endsWith(NAME_SUFFIX);
        // CASCADE also empties every table that refers to users: addresses, bookings, the rows
        // that belong to bookings (payments, charges, timeline events, handover codes, receipts)
        // and support issues. Row triggers do not run on truncate.
        jdbc.sql(
                        "truncate users, sessions, audit_events, payment_webhook_events,"
                                + " visit_slot_counters, receipt_counters restart identity cascade")
                .update();
    }

    private static Map<String, Object> fromEnvironment(String url) {
        if (!url.startsWith("jdbc:postgresql:")) {
            throw new IllegalStateException(URL + " must start with jdbc:postgresql:");
        }
        String path = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
        if (!path.endsWith(NAME_SUFFIX)) {
            throw new IllegalStateException(
                    "The tests delete all rows, so the database of "
                            + URL
                            + " must have a name that ends with "
                            + NAME_SUFFIX);
        }
        return Map.of(
                "spring.datasource.url", url,
                "spring.datasource.username", env("TEST_DATABASE_USERNAME"),
                "spring.datasource.password", env("TEST_DATABASE_PASSWORD"));
    }

    @SuppressWarnings("resource") // Runs until the tests end; Testcontainers then removes it.
    private static Map<String, Object> startContainer() {
        PostgreSQLContainer container =
                new PostgreSQLContainer(IMAGE)
                        .withDatabaseName("elite_cloak_room" + NAME_SUFFIX)
                        .withCommand("postgres", "-c", "fsync=off", "-c", "timezone=UTC");
        container.start();
        return Map.of(
                "spring.datasource.url", container.getJdbcUrl(),
                "spring.datasource.username", container.getUsername(),
                "spring.datasource.password", container.getPassword());
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }
}
