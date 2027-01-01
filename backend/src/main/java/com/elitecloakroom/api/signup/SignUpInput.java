package com.elitecloakroom.api.signup;

import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.signup.SignUpException.FieldProblem;
import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import com.elitecloakroom.api.user.PhoneNumber;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Checks the fields of the sign-up screens, with the same rules as the constraints of {@code
 * users}, and collects every problem at once. A message never repeats the value.
 */
final class SignUpInput {

    /** {@code users_full_name_check}. */
    static final int MAX_NAME = 100;

    /** {@code users_email_check}. */
    static final int MAX_EMAIL = 254;

    /** Stricter than {@code users_email_check}: also a dot after the {@code @}. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private SignUpInput() {}

    /** The phone in E.164, or {@code null} after adding a problem. */
    static PhoneNumber phone(String value, List<FieldProblem> problems) {
        if (value == null || value.isBlank()) {
            problems.add(new FieldProblem("phone", "Enter your mobile number."));
            return null;
        }
        try {
            return PhoneNumber.parse(value);
        } catch (InvalidPhoneNumberException invalid) {
            problems.add(new FieldProblem("phone", "Enter a valid 10-digit mobile number."));
            return null;
        }
    }

    /**
     * The name without spaces around it, as {@code users_full_name_check} wants it, or {@code null}
     * after adding a problem.
     */
    static String fullName(String value, List<FieldProblem> problems) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            problems.add(new FieldProblem("fullName", "Enter your full name."));
            return null;
        }
        if (name.codePointCount(0, name.length()) > MAX_NAME) {
            problems.add(
                    new FieldProblem(
                            "fullName", "Use at most " + MAX_NAME + " characters for your name."));
            return null;
        }
        if (name.codePoints().anyMatch(SignUpInput::isControl)
                || name.codePoints().noneMatch(Character::isLetter)) {
            problems.add(new FieldProblem("fullName", "Enter your name with letters."));
            return null;
        }
        return name;
    }

    /**
     * The address without spaces around it, or {@code null} if none was given (it is optional) or a
     * problem was added.
     */
    static String email(String value, List<FieldProblem> problems) {
        String email = value == null ? "" : value.strip();
        if (email.isEmpty()) {
            return null;
        }
        if (email.length() > MAX_EMAIL
                || email.codePoints().anyMatch(SignUpInput::isControl)
                || !EMAIL.matcher(email).matches()) {
            problems.add(new FieldProblem("email", "Enter a valid email address."));
            return null;
        }
        return email;
    }

    /** Adds one problem per rule of {@link PasswordPolicy} that the password breaks. */
    static void password(
            String value, PhoneNumber phone, PasswordPolicy policy, List<FieldProblem> problems) {
        if (value == null || value.isEmpty()) {
            problems.add(new FieldProblem("password", "Choose a password."));
            return;
        }
        for (PasswordPolicy.Problem problem :
                policy.check(value, phone == null ? null : phone.e164())) {
            problems.add(new FieldProblem("password", "The password " + problem.message() + "."));
        }
    }

    static void acceptedTerms(Boolean value, List<FieldProblem> problems) {
        if (!Boolean.TRUE.equals(value)) {
            problems.add(
                    new FieldProblem(
                            "acceptedTerms",
                            "Agree to the Terms of Use and the Privacy Policy to continue."));
        }
    }

    /** Control characters and line breaks, which a name or an address never needs. */
    private static boolean isControl(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isISOControl(codePoint)
                || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR
                || type == Character.SURROGATE
                || type == Character.UNASSIGNED;
    }
}
