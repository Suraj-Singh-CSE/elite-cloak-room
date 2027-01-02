package com.elitecloakroom.api.platform;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains why the API refuses DATABASE_URL or REDIS_URL, without printing the address. */
class InvalidConnectionUrlFailureAnalyzer
        extends AbstractFailureAnalyzer<InvalidConnectionUrlException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidConnectionUrlException cause) {
        return new FailureAnalysis(cause.getMessage(), cause.action(), cause);
    }
}
