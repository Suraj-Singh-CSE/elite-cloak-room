package com.elitecloakroom.api.login;

import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import com.elitecloakroom.api.user.PhoneNumber;
import java.util.Locale;
import java.util.Objects;

/**
 * What a person typed into "Email or mobile number": an Indian mobile number if it reads as one,
 * otherwise an email address, compared without regard to case.
 *
 * @param phone the number, or {@code null} for an email address
 * @param email the address in lower case, or {@code null} for a number
 */
record LoginIdentifier(PhoneNumber phone, String email) {

    static LoginIdentifier parse(String text) {
        Objects.requireNonNull(text, "text");
        try {
            return new LoginIdentifier(PhoneNumber.parse(text), null);
        } catch (InvalidPhoneNumberException notAPhone) {
            return new LoginIdentifier(null, text.strip().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * The same text for every way of typing the same phone or email, for rate limits and the
     * failures of unknown identifiers. It is hashed before it reaches Redis.
     */
    String subject() {
        return phone != null ? "phone:" + phone.e164() : "email:" + email;
    }

    /** Hides the phone and the email. */
    @Override
    public String toString() {
        return phone != null ? "LoginIdentifier[phone]" : "LoginIdentifier[email]";
    }
}
