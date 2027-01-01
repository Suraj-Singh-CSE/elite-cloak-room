package com.elitecloakroom.api.auth;

/**
 * A refresh token was refused. The client always gets the same answer, whatever the reason, so it
 * cannot learn which tokens exist. The reason is for the log and the tests.
 */
public class RefreshTokenRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the token was refused. */
    public enum Reason {
        /** Not a token of the right format. */
        MALFORMED,
        /** No session has this token. */
        UNKNOWN,
        /** The session has run out. */
        EXPIRED,
        /** The session was ended, for example by logging out. */
        REVOKED,
        /** The token had been rotated already: its whole family was ended. */
        REUSED,
        /** The token was rotated a moment ago by another request, such as another tab. */
        CONCURRENT,
        /** The account is locked, disabled or gone. */
        ACCOUNT_NOT_ACTIVE
    }

    private final Reason reason;

    RefreshTokenRejectedException(Reason reason) {
        super("Refresh token refused: " + reason.name());
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
