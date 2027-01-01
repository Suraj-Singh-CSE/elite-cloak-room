package com.elitecloakroom.api.security;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** The signing keys and the access tokens. */
@Configuration(proxyBeanMethods = false)
class TokenConfiguration {

    /** Read from the environment here, not bound to a class, so no error message can show them. */
    @Bean
    JwtKeys jwtKeys(Environment environment, AuthProperties properties) {
        return JwtKeys.of(
                environment.getProperty("app.auth.jwt-secret"),
                environment.getProperty("app.auth.jwt-secret-previous"),
                properties.randomJwtSecret());
    }

    @Bean
    AccessTokens accessTokens(JwtKeys keys, AuthProperties properties, Clock clock) {
        return new AccessTokens(keys, properties, clock);
    }
}
