package com.elitecloakroom.api.booking;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Makes the Booking ID shown to students: {@code ECR-} and 8 characters of Crockford base32 ({@code
 * 0-9} and {@code A-Z} without {@code I}, {@code L}, {@code O} and {@code U}), such as {@code
 * ECR-7K3M9QXD}. Each character comes from {@link SecureRandom}: 40 random bits, so a reference can
 * be neither guessed nor counted, and it says nothing about how many bookings exist.
 *
 * <p>A reference that is already taken is drawn again, up to {@value #MAX_TRIES} times. The unique
 * constraint {@code bookings_reference_key} stays the last guard: two requests that draw the same
 * new reference at the same moment (about one chance in a trillion) get a {@code
 * DataIntegrityViolationException} on save, and the caller may retry.
 */
@Component
public class BookingReferences {

    static final String PREFIX = "ECR-";
    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    static final int LENGTH = 8;
    static final int MAX_TRIES = 5;

    private static final Pattern FORMAT = Pattern.compile("ECR-[0-9A-HJKMNP-TV-Z]{8}");

    private final BookingRepository bookings;
    private final RandomGenerator random;

    @Autowired
    BookingReferences(BookingRepository bookings) {
        this(bookings, new SecureRandom());
    }

    /** For tests, with a random source of their own. */
    BookingReferences(BookingRepository bookings, RandomGenerator random) {
        this.bookings = bookings;
        this.random = random;
    }

    /**
     * A reference that no stored booking has.
     *
     * @throws IllegalStateException if {@value #MAX_TRIES} references in a row were taken, which
     *     means the random source is broken
     */
    public String newReference() {
        for (int i = 0; i < MAX_TRIES; i++) {
            String reference = draw();
            if (!bookings.existsByReference(reference)) {
                return reference;
            }
        }
        throw new IllegalStateException("Could not find an unused booking reference");
    }

    /** A random reference, without checking whether it is taken. */
    String draw() {
        StringBuilder reference = new StringBuilder(PREFIX.length() + LENGTH).append(PREFIX);
        for (int i = 0; i < LENGTH; i++) {
            reference.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return reference.toString();
    }

    /**
     * Whether the text has the format of a reference. Check input with it before a lookup; a valid
     * format does not mean the booking exists or belongs to the caller.
     */
    public static boolean isValid(String reference) {
        return reference != null && FORMAT.matcher(reference).matches();
    }
}
