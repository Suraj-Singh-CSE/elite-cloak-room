package com.elitecloakroom.api.environment;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains which setting is not allowed where the API runs, instead of a long stack trace. */
class DeploymentEnvironmentFailureAnalyzer
        extends AbstractFailureAnalyzer<DeploymentEnvironmentException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, DeploymentEnvironmentException cause) {
        return new FailureAnalysis(
                cause.getMessage(), cause.action() + " See docs/deploy-staging.md.", cause);
    }
}
