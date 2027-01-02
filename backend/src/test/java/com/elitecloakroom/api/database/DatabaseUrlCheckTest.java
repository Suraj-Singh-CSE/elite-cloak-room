package com.elitecloakroom.api.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.ApiApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class DatabaseUrlCheckTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://localhost:5432/elite_cloak_room",
                "jdbc:postgresql://127.0.0.1/elite_cloak_room",
                "jdbc:postgresql://[::1]:5432/elite_cloak_room",
                "jdbc:postgresql://LOCALHOST/db?sslmode=disable",
                "jdbc:postgresql://localhost:1,127.0.0.1:2/db",
                "jdbc:postgresql:elite_cloak_room",
                "jdbc:postgresql:///elite_cloak_room",
                "jdbc:postgresql://db.example.com/app?sslmode=require",
                "jdbc:postgresql://db.example.com:5432/app?user=a&sslmode=verify-full",
                "jdbc:postgresql://db.example.com/app?SSLMode=Verify-CA",
                "JDBC:POSTGRESQL://db.example.com/app?sslmode=REQUIRE&channelBinding=require",
                "jdbc:postgresql://localhost/db,x?sslmode=require"
            })
    void acceptsThisComputerOrAnEncryptedConnection(String url) {
        assertThatNoException().isThrownBy(() -> DatabaseUrlCheck.check(url));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "jdbc:postgresql://db.example.com/app",
                "jdbc:postgresql://db.example.com/app?sslmode=disable",
                "jdbc:postgresql://db.example.com/app?sslmode=prefer",
                "jdbc:postgresql://db.example.com/app?sslmode=allow",
                "jdbc:postgresql://db.example.com/app?sslmode=",
                "jdbc:postgresql://db.example.com/app?ssl=true",
                "jdbc:postgresql://db.example.com/app?sslmode=require&sslmode=disable",
                "jdbc:postgresql://db.example.com/app#sslmode=require",
                "jdbc:postgresql://localhost,db.example.com/app",
                "jdbc:postgresql://10.0.0.5/app",
                "jdbc:postgresql://localhost.example.com/app",
                "jdbc:postgresql://127.0.0.2/app",
                "jdbc:mysql://localhost/app",
                ""
            })
    void refusesAnotherComputerWithoutEncryption(String url) {
        assertThatThrownBy(() -> DatabaseUrlCheck.check(url))
                .isInstanceOf(InsecureDatabaseUrlException.class);
    }

    @Test
    void acceptsANamedPrivateHostWithoutEncryption() {
        assertThatNoException()
                .isThrownBy(
                        () ->
                                DatabaseUrlCheck.check(
                                        "jdbc:postgresql://db:5432/app", java.util.List.of("DB")));
        assertThatThrownBy(
                        () ->
                                DatabaseUrlCheck.check(
                                        "jdbc:postgresql://db,db2/app", java.util.List.of("db")))
                .isInstanceOf(InsecureDatabaseUrlException.class)
                .hasMessageContaining("db2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"db.example.com", "10.0.0.5", "localhost", "db:5432", "-db"})
    void refusesAPrivateHostThatIsNotOneWord(String name) {
        assertThatThrownBy(
                        () ->
                                DatabaseUrlCheck.check(
                                        "jdbc:postgresql://localhost/app", java.util.List.of(name)))
                .isInstanceOf(InsecureDatabaseUrlException.class)
                .hasMessageContaining("app.database.plaintext-hosts");
    }

    @Test
    void namesTheHostButNoSecret() {
        assertThatThrownBy(
                        () ->
                                DatabaseUrlCheck.check(
                                        "jdbc:postgresql://admin:hunter2@db.example.com:5432/app"
                                                + "?password=hunter2&sslmode=prefer"))
                .hasMessageContaining("db.example.com")
                .message()
                .doesNotContain("hunter2", "admin", "5432", "app");
    }

    /** The whole API, with the settings of production and a remote address without TLS. */
    @Test
    void refusesToStart(CapturedOutput output) {
        SpringApplicationBuilder api =
                new SpringApplicationBuilder(ApiApplication.class)
                        .properties(
                                "server.port=0",
                                "spring.datasource.url=jdbc:postgresql://db.example.com/app"
                                        + "?password=hunter2",
                                "spring.datasource.username=admin",
                                "spring.datasource.password=hunter2",
                                // Valid, so that only the database address can stop the start.
                                "spring.data.redis.password=unused",
                                "app.pepper=0123456789abcdef0123456789abcdef");
        assertThatThrownBy(api::run).hasRootCauseInstanceOf(InsecureDatabaseUrlException.class);
        assertThat(output)
                .contains("APPLICATION FAILED TO START", "db.example.com", "sslmode=require")
                .doesNotContain("hunter2");
    }
}
