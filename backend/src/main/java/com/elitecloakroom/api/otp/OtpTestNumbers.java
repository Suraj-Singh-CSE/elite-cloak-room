package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import com.elitecloakroom.api.user.PhoneNumber;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Test phone numbers of a staging server ({@code app.otp.test-numbers}, {@code
 * APP_OTP_TEST_NUMBERS}): for these numbers only, every OTP code is {@value #FIXED_CODE} and
 * nothing is sent. Everything else stays as for any number: the limits, the cooldown, the 5 tries,
 * the expiry, the HMAC in Redis and the answers. Other numbers keep their random codes.
 *
 * <p>Refused in production by {@link com.elitecloakroom.api.environment.Deployment} before the API
 * starts: anyone who knows a test number can log in to its account, so only test data may be on
 * them. See docs/security.md.
 */
public final class OtpTestNumbers {

    /** The code of every test number. Fixed on purpose, so testers need no log and no setting. */
    public static final String FIXED_CODE = "000000";

    /** At most this many test numbers. */
    public static final int MAX = 10;

    /** An entry that may be repeated in a message: digits, +, spaces and dashes, not too long. */
    private static final Pattern PRINTABLE = Pattern.compile("[0-9+ \\-]{1,20}");

    private OtpTestNumbers() {}

    /**
     * The numbers of the setting, in the form of {@link PhoneNumber#parse}. Empty entries (a comma
     * at the end) are skipped, and a number given twice counts once.
     *
     * @throws IllegalArgumentException if an entry is not an Indian mobile number, or there are
     *     more than {@value #MAX} numbers; the message names the entry by its position
     */
    public static Set<PhoneNumber> parse(List<String> entries) {
        if (entries == null || entries.isEmpty()) {
            return Set.of();
        }
        Set<PhoneNumber> numbers = new LinkedHashSet<>();
        int position = 0;
        for (String entry : entries) {
            position++;
            String text = entry == null ? "" : entry.strip();
            if (text.isEmpty()) {
                continue;
            }
            try {
                numbers.add(PhoneNumber.parse(text));
            } catch (InvalidPhoneNumberException invalid) {
                String shown = PRINTABLE.matcher(text).matches() ? " (" + text + ")" : "";
                throw new IllegalArgumentException(
                        "Entry "
                                + position
                                + shown
                                + " is not an Indian mobile number such as +919000000001.");
            }
        }
        if (numbers.size() > MAX) {
            throw new IllegalArgumentException(
                    numbers.size() + " test numbers are given; at most " + MAX + " are allowed.");
        }
        return Collections.unmodifiableSet(numbers);
    }
}
