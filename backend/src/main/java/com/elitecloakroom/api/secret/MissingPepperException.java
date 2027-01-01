package com.elitecloakroom.api.secret;

/** The server secret is missing or too short. The message never contains the secret. */
public class MissingPepperException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    MissingPepperException(String message) {
        super(message);
    }
}
