package com.elitecloakroom.api.account;

import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import com.elitecloakroom.api.user.PhoneNumber;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What a person typed in "Mobile number or email" (B4 step 1): a phone number, or an email address
 * that leads to the phone of its account. Prints without the value.
 *
 * @param phone the number typed, or {@code null} for an email address
 * @param email the address typed, in lower case, or {@code null} for a phone number
 */
record Identifier(PhoneNumber phone, String email) {

    /** The longest email address that {@code users.email} accepts. */
    static final int MAX_EMAIL = 254;

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]+");

    /**
     * @throws AccountException if the text is neither; the answer does not repeat it
     */
    static Identifier parse(String text) {
        if (text == null) {
            throw AccountException.identifierInvalid();
        }
        String stripped = text.strip();
        if (stripped.contains("@")) {
            if (stripped.length() > MAX_EMAIL || !EMAIL.matcher(stripped).matches()) {
                throw AccountException.identifierInvalid();
            }
            return new Identifier(null, stripped.toLowerCase(Locale.ROOT));
        }
        try {
            return new Identifier(PhoneNumber.parse(stripped), null);
        } catch (InvalidPhoneNumberException invalid) {
            throw AccountException.identifierInvalid();
        }
    }

    boolean isPhone() {
        return phone != null;
    }

    /** The subject of the rate limits of this identifier; the limiter stores only its HMAC. */
    String rateLimitSubject() {
        return isPhone() ? "phone:" + phone.e164() : "email:" + email;
    }

    @Override
    public String toString() {
        return isPhone() ? "Identifier[" + phone + "]" : "Identifier[email]";
    }
}
