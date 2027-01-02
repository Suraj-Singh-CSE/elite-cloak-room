package com.elitecloakroom.api.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.database.DatabaseUrlCheck;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConnectionUrlsTest {

    @Test
    void turnsRendersInternalAddressIntoJdbcWithTls() {
        ConnectionUrls.Database database =
                ConnectionUrls.database(
                        "postgresql://ecr_user:s3cr3tPass@dpg-abc123-a/ecr_staging", Set.of());

        assertThat(database.jdbcUrl())
                .isEqualTo("jdbc:postgresql://dpg-abc123-a/ecr_staging?sslmode=require");
        assertThat(database.username()).isEqualTo("ecr_user");
        assertThat(database.password()).isEqualTo("s3cr3tPass");
        DatabaseUrlCheck.check(database.jdbcUrl());
    }

    @Test
    void keepsThePortAndAStrongerSslModeAndDropsOtherParameters() {
        ConnectionUrls.Database database =
                ConnectionUrls.database(
                        "postgres://u:p@ep-cool-1.ap-southeast-1.aws.neon.tech:5433/neondb"
                                + "?sslmode=verify-full&channel_binding=require",
                        Set.of());

        assertThat(database.jdbcUrl())
                .isEqualTo(
                        "jdbc:postgresql://ep-cool-1.ap-southeast-1.aws.neon.tech:5433/neondb"
                                + "?sslmode=verify-full");
        assertThat(database.ignoredParameters()).containsExactly("channel_binding");
    }

    @Test
    void decodesTheUserAndPasswordButNotThePlus() {
        ConnectionUrls.Database database =
                ConnectionUrls.database(
                        "postgresql://us%40er:p%40ss%3Aw+rd%2F@db.example.com/app", Set.of());

        assertThat(database.username()).isEqualTo("us@er");
        assertThat(database.password()).isEqualTo("p@ss:w+rd/");
        assertThat(database.jdbcUrl()).doesNotContain("p@ss", "us@er", "%40");
    }

    @Test
    void acceptsAnAtInThePassword() {
        ConnectionUrls.Database database =
                ConnectionUrls.database("postgresql://u:p@ss@db.example.com/app", Set.of());

        assertThat(database.password()).isEqualTo("p@ss");
        assertThat(database.jdbcUrl()).startsWith("jdbc:postgresql://db.example.com/app");
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost", "127.0.0.1", "[::1]"})
    void addsNoSslModeForThisComputer(String host) {
        ConnectionUrls.Database database =
                ConnectionUrls.database("postgresql://u:p@" + host + ":5432/app", Set.of());

        assertThat(database.jdbcUrl()).isEqualTo("jdbc:postgresql://" + host + ":5432/app");
        DatabaseUrlCheck.check(database.jdbcUrl());
    }

    @Test
    void addsNoSslModeForANamedPrivateHost() {
        ConnectionUrls.Database database =
                ConnectionUrls.database("postgresql://u:p@db/app?sslmode=disable", Set.of("db"));

        assertThat(database.jdbcUrl()).isEqualTo("jdbc:postgresql://db/app?sslmode=disable");
        DatabaseUrlCheck.check(database.jdbcUrl(), Set.of("db"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"disable", "allow", "prefer"})
    void refusesAWeakSslModeForAnotherComputer(String mode) {
        assertThatThrownBy(
                        () ->
                                ConnectionUrls.database(
                                        "postgresql://admin:hunter2@db.example.com/app?sslmode="
                                                + mode,
                                        Set.of()))
                .isInstanceOf(InvalidConnectionUrlException.class)
                .hasMessageContaining("db.example.com")
                .hasMessageContaining(mode)
                .message()
                .doesNotContain("hunter2", "admin");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "jdbc:postgresql://db.example.com/app",
                "mysql://u:p@db.example.com/app",
                "postgresql://u:p@db.example.com",
                "postgresql://u:p@db.example.com/",
                "postgresql://db.example.com/app",
                "postgresql://u:p@db.example.com:99999/app",
                "postgresql://u:p@db.example.com:abc/app",
                "postgresql://u:p@a.example.com,b.example.com/app",
                "postgresql://u:p@db.example.com/app?sslmode=nonsense",
                "postgresql://u:p@db.exa mple.com/app",
                "postgresql://u:p@db.example.com/app#x",
                "postgresql://u:p@db.example.com/a/b",
                "postgresql://u:p%zz@db.example.com/app",
                "postgresql://u:p@[zz]/app"
            })
    void refusesWhatIsNotAPostgresAddress(String url) {
        assertThatThrownBy(() -> ConnectionUrls.database(url, Set.of()))
                .isInstanceOf(InvalidConnectionUrlException.class)
                .hasMessageContaining("DATABASE_URL");
    }

    @Test
    void neverRepeatsTheSecretsInAMessage() {
        for (String url :
                new String[] {
                    "postgresql://admin:hunter2@db.example.com:99999/app",
                    "postgresql://admin:hunter2@db.example.com",
                    "postgresql://admin:hunter2@db.example.com/app?sslmode=x",
                    "postgresql://admin:hunter2%zz@db.example.com/app",
                    "redis://admin:hunter2@redis.example.com/99",
                    "redis://admin:hunter2@redis.example.com:0",
                    "redis://admin:hunter2@redis.example.com?x=1"
                }) {
            assertThatThrownBy(
                            () -> {
                                if (url.startsWith("redis")) {
                                    ConnectionUrls.redis(url);
                                } else {
                                    ConnectionUrls.database(url, Set.of());
                                }
                            })
                    .isInstanceOf(InvalidConnectionUrlException.class)
                    .satisfies(
                            failure ->
                                    assertThat(
                                                    failure.getMessage()
                                                            + ((InvalidConnectionUrlException)
                                                                            failure)
                                                                    .action())
                                            .doesNotContain("hunter2", "admin"));
        }
    }

    @Test
    void recordsDoNotPrintTheirSecrets() {
        assertThat(
                        ConnectionUrls.database(
                                        "postgresql://admin:hunter2@db.example.com/app", Set.of())
                                .toString())
                .doesNotContain("hunter2", "admin");
        assertThat(ConnectionUrls.redis("rediss://admin:hunter2@r.example.com").toString())
                .doesNotContain("hunter2", "admin");
    }

    @Test
    void splitsATlsRedisAddress() {
        ConnectionUrls.Redis redis =
                ConnectionUrls.redis("rediss://default:pa%2Fss@singapore-keyvalue.render.com:6380");

        assertThat(redis.host()).isEqualTo("singapore-keyvalue.render.com");
        assertThat(redis.port()).isEqualTo(6380);
        assertThat(redis.username()).isEqualTo("default");
        assertThat(redis.password()).isEqualTo("pa/ss");
        assertThat(redis.ssl()).isTrue();
        assertThat(redis.database()).isNull();
    }

    @Test
    void splitsAPlainRedisAddressOfAPrivateNetwork() {
        ConnectionUrls.Redis redis = ConnectionUrls.redis("redis://red-abc123:6379/2");

        assertThat(redis.host()).isEqualTo("red-abc123");
        assertThat(redis.port()).isEqualTo(6379);
        assertThat(redis.username()).isNull();
        assertThat(redis.password()).isNull();
        assertThat(redis.ssl()).isFalse();
        assertThat(redis.database()).isEqualTo(2);
    }

    @Test
    void readsAPasswordWithoutAUserNameLikeLettuce() {
        assertThat(ConnectionUrls.redis("redis://secret@localhost").password()).isEqualTo("secret");
        assertThat(ConnectionUrls.redis("redis://secret@localhost").username()).isNull();
        assertThat(ConnectionUrls.redis("redis://:secret@localhost").password())
                .isEqualTo("secret");
        assertThat(ConnectionUrls.redis("redis://:secret@localhost").username()).isNull();
        assertThat(ConnectionUrls.redis("redis://[::1]:6379").host()).isEqualTo("::1");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "http://r.example.com",
                "redis-sentinel://r.example.com",
                "redis://r.example.com/16",
                "redis://r.example.com/a",
                "redis://r.example.com?timeout=1",
                "redis://r.example.com:0",
                "redis:///0"
            })
    void refusesWhatIsNotARedisAddress(String url) {
        assertThatThrownBy(() -> ConnectionUrls.redis(url))
                .isInstanceOf(InvalidConnectionUrlException.class)
                .hasMessageContaining("REDIS_URL");
    }
}
