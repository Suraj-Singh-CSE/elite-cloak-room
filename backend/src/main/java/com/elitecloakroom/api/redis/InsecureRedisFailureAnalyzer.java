package com.elitecloakroom.api.redis;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains why the API refuses the Redis settings, without printing the password. */
class InsecureRedisFailureAnalyzer extends AbstractFailureAnalyzer<InsecureRedisException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InsecureRedisException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Set SPRING_DATA_REDIS_HOST, SPRING_DATA_REDIS_PORT and SPRING_DATA_REDIS_PASSWORD,"
                        + " and SPRING_DATA_REDIS_SSL_ENABLED=true unless Redis runs on this"
                        + " computer (localhost, 127.0.0.1, ::1) or on a private Docker network"
                        + " of this server that APP_REDIS_PLAINTEXT_HOSTS names. See"
                        + " docs/local-services.md and docs/deploy-staging.md.",
                cause);
    }
}
