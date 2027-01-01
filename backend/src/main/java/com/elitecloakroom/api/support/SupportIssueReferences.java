package com.elitecloakroom.api.support;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Makes the Issue ID shown to students: {@code ISS-} and 8 characters of Crockford base32, drawn
 * from {@link SecureRandom} like a Booking ID ({@code BookingReferences}): 40 random bits, so it
 * can be neither guessed nor counted. A taken reference is drawn again; the unique constraint
 * {@code support_issues_reference_key} stays the last guard.
 */
@Component
public class SupportIssueReferences {

    static final String PREFIX = "ISS-";
    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    static final int LENGTH = 8;
    static final int MAX_TRIES = 5;

    private static final Pattern FORMAT = Pattern.compile("ISS-[0-9A-HJKMNP-TV-Z]{8}");

    private final SupportIssueRepository issues;
    private final RandomGenerator random;

    @Autowired
    SupportIssueReferences(SupportIssueRepository issues) {
        this(issues, new SecureRandom());
    }

    /** For tests, with a random source of their own. */
    SupportIssueReferences(SupportIssueRepository issues, RandomGenerator random) {
        this.issues = issues;
        this.random = random;
    }

    /**
     * A reference that no stored issue has.
     *
     * @throws IllegalStateException if {@value #MAX_TRIES} references in a row were taken
     */
    public String newReference() {
        for (int i = 0; i < MAX_TRIES; i++) {
            String reference = draw();
            if (!issues.existsByReference(reference)) {
                return reference;
            }
        }
        throw new IllegalStateException("Could not find an unused issue reference");
    }

    String draw() {
        StringBuilder reference = new StringBuilder(PREFIX.length() + LENGTH).append(PREFIX);
        for (int i = 0; i < LENGTH; i++) {
            reference.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return reference.toString();
    }

    /** Whether the text has the format of an Issue ID; says nothing about who owns it. */
    public static boolean isValid(String reference) {
        return reference != null && FORMAT.matcher(reference).matches();
    }
}
