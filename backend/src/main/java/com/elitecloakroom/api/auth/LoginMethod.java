package com.elitecloakroom.api.auth;

/**
 * How a person proved who they are when a login started. Written to the audit log as {@code
 * method}.
 */
public enum LoginMethod {
    /** Phone or email and password. */
    PASSWORD,
    /** A one-time code sent to the phone. */
    OTP
}
