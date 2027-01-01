package com.elitecloakroom.api.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

class RedisConnectionCheckTest {

    /** Spring Boot's Redis setup with our check, but nothing else of the API. */
    private final ApplicationContextRunner api =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class))
                    .withUserConfiguration(
                            RedisConnectionChecker.class, RedisClientConfiguration.class);

    @ParameterizedTest
    @ValueSource(
            strings = {"localhost", "127.0.0.1", "::1", "[::1]", "LOCALHOST", "0:0:0:0:0:0:0:1"})
    void acceptsThisComputerWithoutTls(String host) {
        assertThatNoException()
                .isThrownBy(() -> RedisConnectionCheck.check(null, List.of(host), false, true));
    }

    @Test
    void acceptsAnotherComputerWithTls() {
        assertThatNoException()
                .isThrownBy(
                        () ->
                                RedisConnectionCheck.check(
                                        null, List.of("redis.example.com"), true, true));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"redis.example.com", "10.0.0.5", "127.0.0.2", "localhost.example.com", ""})
    void refusesAnotherComputerWithoutTls(String host) {
        assertThatThrownBy(() -> RedisConnectionCheck.check(null, List.of(host), false, true))
                .isInstanceOf(InsecureRedisException.class)
                .hasMessageContaining("TLS");
    }

    @Test
    void refusesWhenOneOfSeveralHostsIsRemote() {
        assertThatThrownBy(
                        () ->
                                RedisConnectionCheck.check(
                                        null,
                                        List.of("localhost", "redis.example.com"),
                                        false,
                                        true))
                .isInstanceOf(InsecureRedisException.class)
                .hasMessageContaining("redis.example.com");
    }

    @Test
    void refusesAMissingPassword() {
        assertThatThrownBy(
                        () -> RedisConnectionCheck.check(null, List.of("localhost"), false, false))
                .isInstanceOf(InsecureRedisException.class)
                .hasMessageContaining("SPRING_DATA_REDIS_PASSWORD");
    }

    @Test
    void refusesAnAddressWithoutRepeatingIt() {
        assertThatThrownBy(
                        () ->
                                RedisConnectionCheck.check(
                                        "rediss://admin:hunter2@redis.example.com:6380",
                                        List.of("redis.example.com"),
                                        true,
                                        true))
                .isInstanceOf(InsecureRedisException.class)
                .hasMessageContaining("SPRING_DATA_REDIS_URL")
                .message()
                .doesNotContain("hunter2", "admin");
    }

    @Test
    void theApiRefusesARemoteRedisWithoutTls() {
        api.withPropertyValues(
                        "spring.data.redis.host=redis.example.com",
                        "spring.data.redis.port=6380",
                        "spring.data.redis.password=hunter2")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            Throwable failure = context.getStartupFailure();
                            assertThat(failure)
                                    .hasRootCauseInstanceOf(InsecureRedisException.class);
                            InsecureRedisException cause = rootCause(failure);
                            assertThat(cause.getMessage())
                                    .contains("redis.example.com")
                                    .doesNotContain("hunter2", "6380");
                            FailureAnalysis analysis =
                                    new InsecureRedisFailureAnalyzer().analyze(failure);
                            assertThat(analysis.getAction())
                                    .contains("SPRING_DATA_REDIS_SSL_ENABLED=true")
                                    .doesNotContain("hunter2");
                        });
    }

    @Test
    void theApiRefusesAnAddressWithThePasswordInIt() {
        api.withPropertyValues("spring.data.redis.url=rediss://:hunter2@redis.example.com:6380")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure())
                                    .hasRootCauseInstanceOf(InsecureRedisException.class);
                            assertThat(rootCause(context.getStartupFailure()).getMessage())
                                    .doesNotContain("hunter2");
                        });
    }

    @Test
    void theApiRefusesRedisWithoutPassword() {
        api.withPropertyValues("spring.data.redis.host=127.0.0.1")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasRootCauseInstanceOf(InsecureRedisException.class));
    }

    @Test
    void theApiAcceptsARemoteRedisWithTlsAndDoesNotConnectAtStart() {
        api.withPropertyValues(
                        "spring.data.redis.host=redis.example.com",
                        "spring.data.redis.password=hunter2",
                        "spring.data.redis.ssl.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context.getBean(LettuceConnectionFactory.class).isUseSsl())
                                    .isTrue();
                        });
    }

    @Test
    void theApiAcceptsRedisOnThisComputer() {
        api.withPropertyValues(
                        "spring.data.redis.host=127.0.0.1", "spring.data.redis.password=hunter2")
                .run(context -> assertThat(context).hasNotFailed());
    }

    private static InsecureRedisException rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return (InsecureRedisException) cause;
    }
}
