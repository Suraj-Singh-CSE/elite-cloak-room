package com.elitecloakroom.api.security;

import java.time.Duration;

/** The settings of application.yaml, for tests without Spring. */
final class TestAuthProperties {

    static final String ISSUER = "elite-cloak-room-api";
    static final String AUDIENCE = "elite-cloak-room";

    private TestAuthProperties() {}

    static AuthProperties create() {
        return new AuthProperties(
                ISSUER,
                AUDIENCE,
                Duration.ofMinutes(15),
                Duration.ofDays(30),
                Duration.ofSeconds(30),
                Duration.ofSeconds(5),
                4,
                false);
    }
}
