package com.elitecloakroom.api.security;

/**
 * {@code JWT_SECRET} or {@code JWT_SECRET_PREVIOUS} is missing or too weak. Never holds the key.
 */
public class InvalidJwtSecretException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InvalidJwtSecretException(String message) {
        super(message);
    }
}
