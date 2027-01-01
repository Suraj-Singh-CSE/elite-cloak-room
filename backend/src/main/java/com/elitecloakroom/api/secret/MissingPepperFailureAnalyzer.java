package com.elitecloakroom.api.secret;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains how to set the server secret when the API cannot start without it. */
class MissingPepperFailureAnalyzer extends AbstractFailureAnalyzer<MissingPepperException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, MissingPepperException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Set APP_PEPPER to a random value of at least 32 characters, for example from"
                        + " \"openssl rand -hex 32\", and keep it secret. See docs/security.md.",
                cause);
    }
}
