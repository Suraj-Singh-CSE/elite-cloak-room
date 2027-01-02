package com.elitecloakroom.api.platform;

import com.elitecloakroom.api.database.DatabaseUrlCheck;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.logging.Log;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * Reads {@code DATABASE_URL} and {@code REDIS_URL}, the single addresses that hosting platforms
 * give, and turns them into {@code spring.datasource.*} and {@code spring.data.redis.*} with {@link
 * ConnectionUrls}. Both are optional: without them nothing changes, and {@code
 * SPRING_DATASOURCE_URL}, {@code SPRING_DATA_REDIS_HOST} and the rest are used as before. Setting
 * one address together with its separate settings is refused, so it is always clear which one is
 * used. See docs/deployment-contract.md.
 *
 * <p>The settings are put right after the environment variables, so they win over the files of the
 * API (application-dev.yaml included) but not over system properties or the command line.
 */
public class ConnectionUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SOURCE_NAME = "platformConnectionUrls";

    private static final List<String> DATABASE_SETTINGS =
            List.of(
                    "spring.datasource.url",
                    "spring.datasource.username",
                    "spring.datasource.password");

    private static final List<String> REDIS_SETTINGS =
            List.of(
                    "spring.data.redis.url",
                    "spring.data.redis.host",
                    "spring.data.redis.port",
                    "spring.data.redis.username",
                    "spring.data.redis.password",
                    "spring.data.redis.ssl.enabled",
                    "spring.data.redis.database");

    /** The sources that a person sets for one start; the files of the API are not among them. */
    private static final List<String> EXPLICIT_SOURCES =
            List.of(
                    "commandLineArgs",
                    StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
                    StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);

    private final Log log;

    public ConnectionUrlEnvironmentPostProcessor(DeferredLogFactory logs) {
        this.log = logs.getLog(ConnectionUrlEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() {
        // After the files of the API are read (ConfigDataEnvironmentPostProcessor).
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public void postProcessEnvironment(
            ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> settings = new LinkedHashMap<>();

        String databaseUrl = environment.getProperty(ConnectionUrls.DATABASE_URL, "");
        if (!databaseUrl.isBlank()) {
            refuseBoth(environment, ConnectionUrls.DATABASE_URL, DATABASE_SETTINGS);
            Set<String> plaintextHosts;
            try {
                plaintextHosts =
                        PrivateHosts.parse(
                                Binder.get(environment)
                                        .bind(
                                                DatabaseUrlCheck.PLAINTEXT_HOSTS,
                                                Bindable.listOf(String.class))
                                        .orElse(List.of()),
                                DatabaseUrlCheck.PLAINTEXT_HOSTS);
            } catch (IllegalArgumentException invalid) {
                throw new InvalidConnectionUrlException(
                        invalid.getMessage(),
                        "Fix APP_DATABASE_PLAINTEXT_HOSTS. See docs/deployment-contract.md.");
            }
            ConnectionUrls.Database database = ConnectionUrls.database(databaseUrl, plaintextHosts);
            settings.put("spring.datasource.url", database.jdbcUrl());
            settings.put("spring.datasource.username", database.username());
            if (database.password() != null) {
                settings.put("spring.datasource.password", database.password());
            }
            log.info("The database settings come from DATABASE_URL.");
            if (!database.ignoredParameters().isEmpty()) {
                log.info(
                        "Parameters of DATABASE_URL that the API does not use: "
                                + String.join(", ", database.ignoredParameters()));
            }
        }

        String redisUrl = environment.getProperty(ConnectionUrls.REDIS_URL, "");
        if (!redisUrl.isBlank()) {
            refuseBoth(environment, ConnectionUrls.REDIS_URL, REDIS_SETTINGS);
            ConnectionUrls.Redis redis = ConnectionUrls.redis(redisUrl);
            settings.put("spring.data.redis.host", redis.host());
            settings.put("spring.data.redis.port", redis.port());
            settings.put("spring.data.redis.ssl.enabled", redis.ssl());
            if (redis.username() != null) {
                settings.put("spring.data.redis.username", redis.username());
            }
            if (redis.password() != null) {
                settings.put("spring.data.redis.password", redis.password());
            }
            if (redis.database() != null) {
                settings.put("spring.data.redis.database", redis.database());
            }
            log.info(
                    "The Redis settings come from REDIS_URL ("
                            + (redis.ssl() ? "with" : "without")
                            + " TLS).");
        }

        if (settings.isEmpty()) {
            return;
        }
        PropertySource<?> source = new MapPropertySource(SOURCE_NAME, settings);
        if (environment
                .getPropertySources()
                .contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            environment
                    .getPropertySources()
                    .addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source);
        } else {
            environment.getPropertySources().addLast(source);
        }
    }

    private static void refuseBoth(
            ConfigurableEnvironment environment, String variable, List<String> separate) {
        for (String sourceName : EXPLICIT_SOURCES) {
            PropertySource<?> source = environment.getPropertySources().get(sourceName);
            if (source == null) {
                continue;
            }
            for (String name : separate) {
                Object value = source.getProperty(name);
                if (value != null && !value.toString().isBlank()) {
                    String shown =
                            name.toUpperCase(java.util.Locale.ROOT)
                                    .replace('.', '_')
                                    .replace("-", "");
                    throw new InvalidConnectionUrlException(
                            variable + " and " + shown + " are both set.",
                            "Set either "
                                    + variable
                                    + " or the separate settings, not both. See"
                                    + " docs/deployment-contract.md.");
                }
            }
        }
    }
}
