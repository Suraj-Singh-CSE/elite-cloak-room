package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ApiPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ApiProperties.class)
    static class Properties {}

    /** Uses the real application.yaml. */
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(Properties.class);

    @Test
    void allowsNoOriginByDefault() {
        runner.run(
                context -> {
                    ApiProperties properties = context.getBean(ApiProperties.class);
                    assertThat(properties.webOrigins()).isEmpty();
                    assertThat(properties.hsts()).isTrue();
                });
    }

    @Test
    void readsSeveralOrigins() {
        runner.withPropertyValues("WEB_ORIGIN=https://example.com, http://localhost:3000")
                .run(
                        context ->
                                assertThat(context.getBean(ApiProperties.class).webOrigins())
                                        .containsExactly(
                                                "https://example.com", "http://localhost:3000"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "*",
                "https://*.example.com",
                "https://example.com,*",
                "https://example.com/",
                "https://example.com/path",
                "http://example.com",
                "example.com",
                "null"
            })
    void refusesAnythingButExactOrigins(String origins) {
        runner.withPropertyValues("WEB_ORIGIN=" + origins)
                .run(
                        context ->
                                assertThat(context)
                                        .getFailure()
                                        .hasStackTraceContaining("WEB_ORIGIN must be a list"));
    }
}
