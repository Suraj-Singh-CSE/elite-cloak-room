package com.elitecloakroom.api.database;

/** The database address would send data without encryption. The message holds no secret. */
public class InsecureDatabaseUrlException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InsecureDatabaseUrlException(String message) {
        super(message);
    }
}
