package com.elitecloakroom.api.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.ApiApplication;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

@ExtendWith(OutputCaptureExtension.class)
class ConnectionUrlEnvironmentPostProcessorTest {

    private final ConnectionUrlEnvironmentPostProcessor processor =
            new ConnectionUrlEnvironmentPostProcessor(new DeferredLogs());

    /** An environment whose variables are exactly these, and the files of the API below them. */
    private static StandardEnvironment environment(
            Map<String, Object> variables, Map<String, Object> files) {
        StandardEnvironment environment = new StandardEnvironment();
        environment
                .getPropertySources()
                .replace(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        new SystemEnvironmentPropertySource(
                                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                new HashMap<>(variables)));
        environment
                .getPropertySources()
                .replace(
                        StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
                        new MapPropertySource(
                                StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
                                new HashMap<>()));
        environment.getPropertySources().addLast(new MapPropertySource("files", files));
        return environment;
    }

    private void process(StandardEnvironment environment) {
        processor.postProcessEnvironment(environment, new SpringApplication());
    }

    @Test
    void changesNothingWithoutTheAddresses() {
        StandardEnvironment environment =
                environment(Map.of("SPRING_DATASOURCE_URL", "jdbc:postgresql://x/y"), Map.of());

        process(environment);

        assertThat(
                        environment
                                .getPropertySources()
                                .contains(ConnectionUrlEnvironmentPostProcessor.SOURCE_NAME))
                .isFalse();
        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://x/y");
    }

    @Test
    void setsTheDatabaseAndRedisAboveTheFilesOfTheApi() {
        StandardEnvironment environment =
                environment(
                        Map.of(
                                "DATABASE_URL", "postgresql://app:dbpass@dpg-abc-a/app",
                                "REDIS_URL", "redis://default:redispass@red-abc:6379"),
                        Map.of(
                                "spring.datasource.url", "jdbc:postgresql://127.0.0.1/dev",
                                "spring.datasource.password", "dev",
                                "spring.data.redis.host", "127.0.0.1"));

        process(environment);

        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://dpg-abc-a/app?sslmode=require");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("app");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("dbpass");
        assertThat(environment.getProperty("spring.data.redis.host")).isEqualTo("red-abc");
        assertThat(environment.getProperty("spring.data.redis.port")).isEqualTo("6379");
        assertThat(environment.getProperty("spring.data.redis.username")).isEqualTo("default");
        assertThat(environment.getProperty("spring.data.redis.password")).isEqualTo("redispass");
        assertThat(environment.getProperty("spring.data.redis.ssl.enabled")).isEqualTo("false");
    }

    @Test
    void usesThePrivateDatabaseHostsOfTheSettings() {
        StandardEnvironment environment =
                environment(
                        Map.of(
                                "DATABASE_URL",
                                "postgresql://app:p@db/app",
                                "APP_DATABASE_PLAINTEXT_HOSTS",
                                "db"),
                        Map.of());

        process(environment);

        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db/app");
    }

    @Test
    void refusesAPrivateHostThatIsNotOneWord() {
        StandardEnvironment environment =
                environment(
                        Map.of(
                                "DATABASE_URL",
                                "postgresql://app:p@db.example.com/app",
                                "APP_DATABASE_PLAINTEXT_HOSTS",
                                "db.example.com"),
                        Map.of());

        assertThatThrownBy(() -> process(environment))
                .isInstanceOf(InvalidConnectionUrlException.class)
                .hasMessageContaining("app.database.plaintext-hosts");
    }

    @Test
    void refusesTheAddressTogetherWithItsSeparateSettings() {
        for (List<String> pair :
                List.of(
                        List.of("DATABASE_URL", "SPRING_DATASOURCE_URL"),
                        List.of("DATABASE_URL", "SPRING_DATASOURCE_PASSWORD"),
                        List.of("REDIS_URL", "SPRING_DATA_REDIS_HOST"),
                        List.of("REDIS_URL", "SPRING_DATA_REDIS_PASSWORD"),
                        List.of("REDIS_URL", "SPRING_DATA_REDIS_SSL_ENABLED"))) {
            Map<String, Object> variables = new HashMap<>();
            variables.put(
                    pair.get(0),
                    pair.get(0).equals("DATABASE_URL")
                            ? "postgresql://admin:hunter2@db.example.com/app"
                            : "rediss://admin:hunter2@r.example.com");
            variables.put(pair.get(1), "something");
            StandardEnvironment environment = environment(variables, Map.of());

            assertThatThrownBy(() -> process(environment))
                    .isInstanceOf(InvalidConnectionUrlException.class)
                    .hasMessageContaining(pair.get(0))
                    .hasMessageContaining(pair.get(1))
                    .message()
                    .doesNotContain("hunter2", "admin");
        }
    }

    @Test
    void theFilesOfTheApiDoNotCountAsBothSet() {
        StandardEnvironment environment =
                environment(
                        Map.of("REDIS_URL", "rediss://:p@r.example.com"),
                        Map.of("spring.data.redis.password", "from-application-dev.yaml"));

        process(environment);

        assertThat(environment.getProperty("spring.data.redis.password")).isEqualTo("p");
        assertThat(environment.getProperty("spring.data.redis.ssl.enabled")).isEqualTo("true");
    }

    /** The whole API: the processor is registered, and the reason is shown without the secret. */
    @Test
    void stopsTheApiWithTheReason(CapturedOutput output) {
        SpringApplicationBuilder api =
                new SpringApplicationBuilder(ApiApplication.class)
                        .properties(
                                "server.port=0",
                                "DATABASE_URL=postgresql://admin:hunter2@db.example.com/app"
                                        + "?sslmode=disable");

        assertThatThrownBy(api::run).isInstanceOf(InvalidConnectionUrlException.class);
        assertThat(output)
                .contains("APPLICATION FAILED TO START", "db.example.com", "sslmode=disable")
                .doesNotContain("hunter2", "admin:");
    }
}
