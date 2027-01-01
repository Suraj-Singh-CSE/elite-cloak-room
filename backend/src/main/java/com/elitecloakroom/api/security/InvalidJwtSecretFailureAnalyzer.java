package com.elitecloakroom.api.security;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains what is wrong with the signing key, without printing it. */
class InvalidJwtSecretFailureAnalyzer extends AbstractFailureAnalyzer<InvalidJwtSecretException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidJwtSecretException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Set JWT_SECRET to at least 32 random bytes in base64, made with"
                        + " \"openssl rand -base64 32\". Keep it secret and different on every"
                        + " server. See backend/README.md.",
                cause);
    }
}
