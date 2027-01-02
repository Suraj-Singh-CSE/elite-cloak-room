package com.elitecloakroom.api.web;

import java.util.Locale;

/**
 * Every {@code reason} that an error answer of the API can carry, in one place. The website chooses
 * its message by this key, never by the text of {@code detail}. A key is kebab-case and never
 * changes once the website uses it; a new refusal gets a new constant here.
 *
 * <p>Where two addresses refuse for the same reason, they use the same key (for example {@link
 * #CODE_NOT_ACCEPTED} for sign-up, login and "Forgot password"), even if the status differs. Errors
 * without a reason (401 without a token, 404, 415, 500 …) are told apart by their status.
 */
public enum ErrorReason {

    // Input
    /** Some fields are not valid; {@code errors} lists them (sign-up). */
    INVALID("One or more fields are not valid; see errors"),
    /** Not a 10-digit Indian mobile number, at any address. */
    INVALID_PHONE("Not a valid Indian mobile number"),
    /** Neither a mobile number nor an email address ("Forgot password"). */
    IDENTIFIER_INVALID("Neither a mobile number nor an email address"),

    // Limits
    /** A rate limit refused the request; wait {@code retryAfter} seconds. */
    TOO_MANY_ATTEMPTS("A limit was reached; wait retryAfter seconds"),
    /** A code was sent a moment ago; wait {@code retryAfter} seconds (login). */
    RESEND_COOLDOWN("A code was just sent; wait retryAfter seconds"),

    // Codes and tickets
    /** The code is wrong, expired, used up or was never sent; one answer for all. */
    CODE_NOT_ACCEPTED("The code is wrong, expired, used or was never sent"),
    /** The ticket of a verified phone is unknown, used or expired: verify the phone again. */
    VERIFICATION_EXPIRED("The phone check is no longer valid; verify again"),

    // Sign-up
    /** The phone number cannot be used to sign up: log in instead (after verifying it). */
    PHONE_NOT_AVAILABLE("The number cannot be used to sign up"),
    /** The email address belongs to another account. */
    EMAIL_NOT_AVAILABLE("The email address cannot be used"),

    // Login
    /** Unknown phone/email, no password, wrong password or an account that cannot log in. */
    WRONG_CREDENTIALS("The phone/email or password is wrong"),
    /** Password login is paused after 5 wrong passwords; OTP login still works. */
    PASSWORD_LOGIN_PAUSED("Password login is paused; use a code or wait retryAfter seconds"),

    // Account
    /** The current password given to change it is wrong. */
    CURRENT_PASSWORD_WRONG("The current password is wrong"),
    /** The account has no password yet (OTP only): use "Forgot password" to set one. */
    NO_PASSWORD("The account has no password yet"),
    /** The password changed while this change was checked: try again. */
    PASSWORD_CHANGED_MEANWHILE("The password changed in the meantime"),
    /** The account is locked or disabled. */
    ACCOUNT_NOT_ACTIVE("The account is locked or disabled"),
    /** The login of the access token has ended: log in again. */
    LOGIN_ENDED("The login has ended; log in again"),
    /**
     * The new password breaks rules; {@code problems} lists them, each with a {@code reason} (the
     * {@code PasswordPolicy.Problem} in kebab-case: too-short, too-long, no-number, no-symbol,
     * same-as-old, same-as-phone) and its D17 {@code rule}.
     */
    PASSWORD_RULES("The new password breaks rules; see problems"),

    // Payments
    /** Online payment is switched off ({@code features.onlinePayment}) or not set up. */
    PAYMENTS_UNAVAILABLE("Online payment is not available right now"),
    /** Razorpay did not answer or refused the order: try again in a minute. */
    PAYMENT_PROVIDER_UNAVAILABLE("Razorpay could not be reached; try again"),
    /** The booking is not waiting for payment (a draft, confirmed, cancelled or expired). */
    BOOKING_NOT_PAYABLE("The booking is not waiting for payment"),
    /** The price of the booking has expired: price it again before paying. */
    QUOTE_EXPIRED("The price has expired; price the booking again"),
    /** A payment of this booking is already being taken: wait for its result. */
    PAYMENT_IN_PROGRESS("A payment of this booking is already being processed"),
    /** The answer of the checkout does not belong to this booking or its signature is wrong. */
    PAYMENT_NOT_VERIFIED("The payment details of the checkout are not valid"),

    // Bookings and addresses (part 3.3)
    /** The booking changed since the client read it (another tab): read it again. */
    BOOKING_CHANGED("The booking changed in the meantime; load it again"),
    /** The booking cannot be changed or priced any more (confirmed, cancelled or expired). */
    BOOKING_NOT_EDITABLE("The booking cannot be changed any more"),
    /** The booking cannot be cancelled here (paid already: Phase 4, or final). */
    BOOKING_NOT_CANCELLABLE("The booking cannot be cancelled here"),
    /** Group and Custom plans are not available yet (Phase 3b). */
    PLAN_NOT_AVAILABLE("The plan is not available"),
    /** The campus or city is not served (yet). */
    LOCATION_NOT_AVAILABLE("The location is not served yet"),
    /** The student has the highest number of open bookings; finish or cancel one. */
    TOO_MANY_DRAFTS("Too many unfinished bookings"),
    /** The student has the highest number of saved addresses; remove one first. */
    TOO_MANY_ADDRESSES("Too many saved addresses"),
    /** The address is not one of the caller's saved addresses (or was removed). */
    ADDRESS_NOT_FOUND("The address was not found"),
    /** An add-on that does not exist or cannot be added to the plan. */
    ADD_ON_NOT_AVAILABLE("The add-on is not available"),
    /** The packing service is switched off. */
    PACKING_NOT_AVAILABLE("The packing service is not available"),
    /** The booking needs a pick-up (date, slot and address) first. */
    PICKUP_REQUIRED("Choose a pick-up first"),
    /** The time slot is full; pick another one. {@code visit} says which. */
    SLOT_FULL("The time slot is full"),
    /** The date or time slot is in the past. {@code visit} says which. */
    SLOT_PAST("The date or time slot has passed"),
    /** The date is outside what can be booked. {@code visit} says which. */
    SLOT_OUTSIDE_WINDOW("The date cannot be booked"),
    /** No visits on that date. {@code visit} says which. */
    SLOT_CLOSED("No visits on that date"),
    /** Too little notice for that date or slot. {@code visit} says which. */
    SLOT_TOO_SOON("Too little notice for that date or time slot");

    private final String key;
    private final String meaning;

    ErrorReason(String meaning) {
        this.key = kebabCase(this);
        this.meaning = meaning;
    }

    /**
     * The name of a constant in kebab-case, such as {@code too-short} for {@code TOO_SHORT}: the
     * form of every key, also of the password rules in {@code problems}.
     */
    public static String kebabCase(Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The value of {@code reason} in the answer, such as {@code code-not-accepted}. */
    public String key() {
        return key;
    }

    /** One line for the documentation. */
    public String meaning() {
        return meaning;
    }
}
