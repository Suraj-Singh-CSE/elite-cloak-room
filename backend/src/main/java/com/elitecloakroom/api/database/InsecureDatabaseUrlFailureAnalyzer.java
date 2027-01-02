package com.elitecloakroom.api.database;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains why the API refuses the database address, without printing the address. */
class InsecureDatabaseUrlFailureAnalyzer
        extends AbstractFailureAnalyzer<InsecureDatabaseUrlException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InsecureDatabaseUrlException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Add ?sslmode=require (or verify-ca, verify-full) to SPRING_DATASOURCE_URL, or use"
                        + " DATABASE_URL, which gets sslmode=require by itself. Only a database on"
                        + " this computer (localhost, 127.0.0.1, ::1), or a service of a private"
                        + " network that APP_DATABASE_PLAINTEXT_HOSTS names, may do without. See"
                        + " docs/deployment-contract.md.",
                cause);
    }
}
