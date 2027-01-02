package com.elitecloakroom.api.platform;

/**
 * DATABASE_URL or REDIS_URL cannot be used. The message names the variable and at most the host,
 * never the user name, the password or the rest of the address.
 */
public class InvalidConnectionUrlException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String action;

    InvalidConnectionUrlException(String message, String action) {
        super(message);
        this.action = action;
    }

    /** What to change. */
    public String action() {
        return action;
    }
}
