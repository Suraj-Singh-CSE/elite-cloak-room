package com.elitecloakroom.api.environment;

/**
 * The settings are not allowed where the API runs. The message and the action name settings and
 * environment names only, never a secret.
 */
public class DeploymentEnvironmentException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String action;

    DeploymentEnvironmentException(String message, String action) {
        super(message);
        this.action = action;
    }

    /** What to change, for the start-up report. */
    public String action() {
        return action;
    }
}
