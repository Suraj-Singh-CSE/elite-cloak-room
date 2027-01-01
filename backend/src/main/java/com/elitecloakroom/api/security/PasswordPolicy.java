package com.elitecloakroom.api.security;

import java.text.Normalizer;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The rules for a new password, from the design (D17): at least 8 characters, at least one number
 * and at least one symbol. Also at most 128 characters, which limits the cost of hashing, not the
 * phone number of the account, and not the same as the old password.
 *
 * <p>Characters are counted as Unicode code points after NFKC normalization, as {@link
 * PasswordHasher} hashes them. A symbol is any character that is not a letter, a number or a space.
 */
@Component
public class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    /** Length of an Indian mobile number without the country code. */
    private static final int NATIONAL_NUMBER_DIGITS = 10;

    /** What is wrong with a password. Each has a short English text for the user. */
    public enum Problem {
        TOO_SHORT("must have at least " + MIN_LENGTH + " characters"),
        TOO_LONG("must have at most " + MAX_LENGTH + " characters"),
        NO_NUMBER("must contain a number"),
        NO_SYMBOL("must contain a symbol"),
        SAME_AS_PHONE("must not be your phone number"),
        SAME_AS_OLD("must not be your current password");

        private final String message;

        Problem(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    private final PasswordHasher hasher;

    PasswordPolicy(PasswordHasher hasher) {
        this.hasher = hasher;
    }

    /**
     * Checks a new password, at sign-up or when it is reset.
     *
     * @param phone the phone number of the account in E.164, or {@code null}
     * @return the problems, empty if the password is fine
     */
    public Set<Problem> check(String password, String phone) {
        EnumSet<Problem> problems = EnumSet.noneOf(Problem.class);
        String normalized = Normalizer.normalize(password, Normalizer.Form.NFKC);
        int length = normalized.codePointCount(0, normalized.length());
        if (length < MIN_LENGTH) {
            problems.add(Problem.TOO_SHORT);
        }
        if (length > MAX_LENGTH) {
            problems.add(Problem.TOO_LONG);
        }
        if (normalized.codePoints().noneMatch(Character::isDigit)) {
            problems.add(Problem.NO_NUMBER);
        }
        if (normalized.codePoints().noneMatch(PasswordPolicy::isSymbol)) {
            problems.add(Problem.NO_SYMBOL);
        }
        if (isPhoneNumber(normalized, phone)) {
            problems.add(Problem.SAME_AS_PHONE);
        }
        return Collections.unmodifiableSet(problems);
    }

    /**
     * Checks a new password that replaces the current one. The comparison with the current password
     * costs one hash, so it runs only when the other rules pass.
     *
     * @param currentHash the stored hash of the current password, or {@code null}
     */
    public Set<Problem> checkChange(String password, String phone, String currentHash) {
        Set<Problem> problems = check(password, phone);
        if (problems.isEmpty() && currentHash != null && hasher.matches(password, currentHash)) {
            return Collections.unmodifiableSet(EnumSet.of(Problem.SAME_AS_OLD));
        }
        return problems;
    }

    /** Not a letter, a number, a space or an accent that belongs to a letter. */
    private static boolean isSymbol(int codePoint) {
        int type = Character.getType(codePoint);
        boolean mark =
                type == Character.NON_SPACING_MARK
                        || type == Character.COMBINING_SPACING_MARK
                        || type == Character.ENCLOSING_MARK;
        return !Character.isLetterOrDigit(codePoint)
                && !Character.isWhitespace(codePoint)
                && !Character.isSpaceChar(codePoint)
                && !mark;
    }

    /**
     * The password is the phone number, with or without the country code, once everything but the
     * numbers is removed: "+91 98765-43210!" counts.
     */
    private static boolean isPhoneNumber(String password, String phone) {
        if (phone == null || phone.isBlank()) {
            return false;
        }
        String phoneDigits = digits(phone);
        String passwordDigits = digits(password);
        if (passwordDigits.isEmpty() || password.codePoints().anyMatch(Character::isLetter)) {
            return false;
        }
        String national =
                phoneDigits.length() > NATIONAL_NUMBER_DIGITS
                        ? phoneDigits.substring(phoneDigits.length() - NATIONAL_NUMBER_DIGITS)
                        : phoneDigits;
        return passwordDigits.equals(phoneDigits) || passwordDigits.equals(national);
    }

    private static String digits(String text) {
        StringBuilder digits = new StringBuilder();
        text.codePoints()
                .filter(codePoint -> codePoint >= '0' && codePoint <= '9')
                .forEach(digits::appendCodePoint);
        return digits.toString();
    }
}
