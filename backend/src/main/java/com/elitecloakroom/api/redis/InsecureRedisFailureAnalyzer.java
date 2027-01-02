package com.elitecloakroom.api.redis;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains why the API refuses the Redis settings, without printing the password. */
class InsecureRedisFailureAnalyzer extends AbstractFailureAnalyzer<InsecureRedisException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InsecureRedisException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Set REDIS_URL (rediss://user:password@host:6379), or SPRING_DATA_REDIS_HOST,"
                        + " SPRING_DATA_REDIS_PORT and SPRING_DATA_REDIS_PASSWORD with"
                        + " SPRING_DATA_REDIS_SSL_ENABLED=true, unless Redis runs on this computer"
                        + " (localhost, 127.0.0.1, ::1) or on a private network of the platform"
                        + " that APP_REDIS_PLAINTEXT_HOSTS names. See"
                        + " docs/deployment-contract.md.",
                cause);
    }
}
