package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The API does not start without a good key, and says why without printing the key. */
class TokenConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(Settings.class, TokenConfiguration.class)
                    .withPropertyValues(
                            "app.auth.issuer=elite-cloak-room-api",
                            "app.auth.audience=elite-cloak-room",
                            "app.auth.access-token-lifetime=15m",
                            "app.auth.refresh-token-lifetime=30d",
                            "app.auth.clock-skew=30s",
                            "app.auth.refresh-reuse-grace=5s",
                            "app.auth.password-hash-concurrency=4");

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AuthProperties.class)
    static class Settings {

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }

    @Test
    void doesNotStartWithoutAKey() {
        runner.run(
                context ->
                        assertThat(context)
                                .hasFailed()
                                .getFailure()
                                .rootCause()
                                .isInstanceOf(InvalidJwtSecretException.class)
                                .hasMessageContaining("JWT_SECRET is not set"));
    }

    @Test
    void doesNotStartWithAShortKeyAndDoesNotPrintIt() {
        String shortKey = JwtKeysTest.randomKey(16);
        runner.withPropertyValues("app.auth.jwt-secret=" + shortKey)
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            Throwable failure = context.getStartupFailure();
                            for (Throwable cause = failure;
                                    cause != null;
                                    cause = cause.getCause()) {
                                assertThat(String.valueOf(cause.getMessage()))
                                        .doesNotContain(shortKey);
                            }
                        });
    }

    @Test
    void startsWithAGoodKeyOrWithARandomOneWhenAllowed() {
        runner.withPropertyValues("app.auth.jwt-secret=" + JwtKeysTest.randomKey(32))
                .run(
                        context ->
                                assertThat(context)
                                        .hasNotFailed()
                                        .hasSingleBean(AccessTokens.class));
        runner.withPropertyValues("app.auth.random-jwt-secret=true")
                .run(
                        context ->
                                assertThat(context)
                                        .hasNotFailed()
                                        .hasSingleBean(AccessTokens.class));
    }

    @Test
    void refusesALongerAccessTokenLifetime() {
        runner.withPropertyValues(
                        "app.auth.jwt-secret=" + JwtKeysTest.randomKey(32),
                        "app.auth.access-token-lifetime=16m")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void theFailureAnalyzerIsRegistered() throws Exception {
        StringBuilder factories = new StringBuilder();
        for (URL url :
                Collections.list(
                        getClass().getClassLoader().getResources("META-INF/spring.factories"))) {
            try (var in = url.openStream()) {
                factories.append(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(factories)
                .contains(FailureAnalyzer.class.getName())
                .contains(InvalidJwtSecretFailureAnalyzer.class.getName());
    }
}
