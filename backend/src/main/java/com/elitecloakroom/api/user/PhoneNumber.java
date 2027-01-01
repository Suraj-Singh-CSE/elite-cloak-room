package com.elitecloakroom.api.user;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An Indian mobile number in E.164, such as {@code +919876543210}: the form stored in {@code
 * users.phone}. {@link #parse} accepts what people type: 10 digits starting with 6, 7, 8 or 9, with
 * or without {@code +91}, {@code 91} or {@code 0} in front, and with spaces or dashes anywhere.
 *
 * <p>{@link #toString()} hides all but the last two digits, so a number cannot reach the log by
 * accident. Use {@link #e164()} to get the number itself.
 */
public final class PhoneNumber {

    /** Longer input is refused before it is looked at. */
    static final int MAX_INPUT = 32;

    private static final Pattern SEPARATORS = Pattern.compile("[ \\-]");
    private static final Pattern MOBILE = Pattern.compile("[6-9][0-9]{9}");

    private final String e164;

    private PhoneNumber(String e164) {
        this.e164 = e164;
    }

    /**
     * @throws InvalidPhoneNumberException if the text is not an Indian mobile number; the message
     *     does not repeat the text
     */
    public static PhoneNumber parse(String input) {
        if (input == null || input.length() > MAX_INPUT) {
            throw new InvalidPhoneNumberException();
        }
        String digits = SEPARATORS.matcher(input.strip()).replaceAll("");
        String national;
        if (digits.startsWith("+91")) {
            national = digits.substring(3);
        } else if (digits.length() == 12 && digits.startsWith("91")) {
            national = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            national = digits.substring(1);
        } else {
            national = digits;
        }
        if (!MOBILE.matcher(national).matches()) {
            throw new InvalidPhoneNumberException();
        }
        return new PhoneNumber("+91" + national);
    }

    /** The number in E.164, for storing and for the SMS provider. */
    public String e164() {
        return e164;
    }

    /** {@code +91********10}: enough to recognise a number, not to use it. */
    public String masked() {
        return "+91********" + e164.substring(e164.length() - 2);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PhoneNumber phone && phone.e164.equals(e164);
    }

    @Override
    public int hashCode() {
        return Objects.hash(e164);
    }

    @Override
    public String toString() {
        return masked();
    }
}
