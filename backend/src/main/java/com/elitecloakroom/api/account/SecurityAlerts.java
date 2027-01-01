package com.elitecloakroom.api.account;

import java.util.UUID;

/**
 * Tells the owner of an account about a change that matters for its safety, so that someone who did
 * not make the change can react. Called after the change is stored, never before.
 *
 * <p>TODO(phase-5): send a WhatsApp message and an email ("Your password was changed. Not you?
 * Reset it now.") once notifications exist. Until then {@link NoSecurityAlerts} sends nothing. An
 * implementation must not throw: the change is already stored, so a failed alert must only be
 * logged (without the phone number or the email address).
 */
public interface SecurityAlerts {

    /** How the password was changed. */
    enum PasswordChange {
        /** By the user, logged in, with the current password (D17). */
        CHANGED,
        /** With an OTP on "Forgot password" (B4). */
        RESET
    }

    void passwordChanged(UUID userId, PasswordChange how);
}
