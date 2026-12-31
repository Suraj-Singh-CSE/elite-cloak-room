package com.elitecloakroom.api.settings;

/** settings.json is missing or has a mistake. The message says where. */
public class InvalidSettingsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InvalidSettingsException(String message, Throwable cause) {
        super(message, cause);
    }
}
