package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.PhoneNumber;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Single-use tickets that prove a phone number was verified with an OTP code a short time ago. The
 * step after the code (finishing a sign-up, setting a new password) needs the ticket, not the code
 * again.
 *
 * <ul>
 *   <li>A ticket is 256 random bits from {@link SecureRandom}, 43 characters of URL-safe Base64.
 *   <li>Redis keeps only the SHA-256 of the ticket (in the key) and, in the value, an HMAC of the
 *       purpose and the phone with the server secret, followed by the phone encrypted with
 *       AES-256-GCM under a key derived from the ticket itself. Never the ticket or the number: a
 *       copy of Redis cannot be used to finish a step, and does not reveal the phone, because the
 *       key to the phone is the ticket that only the client has.
 *   <li>A step whose client sends only the ticket, such as a new password after "Forgot password",
 *       reads the phone back with {@link #peekPhone} and {@link #consumePhone}.
 *   <li>A ticket is bound to its phone and purpose: one for {@code SIGN_UP} does not reset a
 *       password, and one for a phone does not work for another.
 *   <li>It expires after {@code app.verified-phone-tickets.valid-for} (15 minutes), or after the
 *       time given to {@link #issue(PhoneNumber, OtpPurpose, Duration)}.
 *   <li>{@link #consume} uses it up in one step of Redis ({@code GETDEL}): of two requests with the
 *       same ticket, exactly one succeeds. A ticket that is presented with the wrong phone or
 *       purpose is used up as well.
 * </ul>
 *
 * <p>Use: after {@link OtpService#verify} answered {@code VERIFIED}, call {@link #issue} and give
 * the ticket to the client. In the next step check everything that cannot fail later, optionally
 * with {@link #isValid}, then call {@link #consume} right before the change, and refuse the request
 * when it answers {@code false}.
 */
@Component
public class VerifiedPhoneTickets {

    private static final int TICKET_BYTES = 32;
    private static final Pattern WELL_FORMED = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Duration SHORTEST = Duration.ofMinutes(1);
    private static final Duration LONGEST = Duration.ofHours(1);
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final char SEPARATOR = '.';

    /**
     * A new ticket, for the client only: never log it or store it.
     *
     * @param value the ticket
     * @param validFor how long it can be used
     */
    public record Ticket(String value, Duration validFor) {

        /** Without the ticket. */
        @Override
        public String toString() {
            return "Ticket[validFor=" + validFor + "]";
        }
    }

    private final RedisCommands redis;
    private final Pepper pepper;
    private final Duration validFor;
    private final SecureRandom random = new SecureRandom();

    VerifiedPhoneTickets(
            RedisCommands redis,
            Pepper pepper,
            @Value("${app.verified-phone-tickets.valid-for:15m}") Duration validFor) {
        if (!allowed(validFor)) {
            throw new IllegalArgumentException(
                    "app.verified-phone-tickets.valid-for must be between 1 minute and 1 hour");
        }
        this.redis = redis;
        this.pepper = pepper;
        this.validFor = validFor;
    }

    /**
     * Issues a ticket for a phone that has just been verified for this purpose.
     *
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public Ticket issue(PhoneNumber phone, OtpPurpose purpose) {
        return issue(phone, purpose, validFor);
    }

    /**
     * The same, with a life of its own, for a step that should be shorter than the default, such as
     * a new password (10 minutes).
     *
     * @param validFor 1 minute to 1 hour
     */
    public Ticket issue(PhoneNumber phone, OtpPurpose purpose, Duration validFor) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(validFor, "validFor");
        if (!allowed(validFor)) {
            throw new IllegalArgumentException("A ticket lives between 1 minute and 1 hour");
        }
        byte[] bytes = new byte[TICKET_BYTES];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String key = key(ticket);
        String value = binding(phone, purpose) + SEPARATOR + seal(ticket, purpose, phone);
        // NX: a ticket never replaces another one. With 256 random bits this cannot happen.
        Boolean stored =
                redis.call(() -> redis.template().opsForValue().setIfAbsent(key, value, validFor));
        if (!Boolean.TRUE.equals(stored)) {
            throw new IllegalStateException("A new ticket was already in Redis");
        }
        return new Ticket(ticket, validFor);
    }

    /**
     * Whether the ticket is still there for this phone and purpose, without using it up. For checks
     * before the change; {@link #consume} must still be called before the change itself.
     *
     * @param ticket what the client sent; anything that is not a ticket is simply not valid
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public boolean isValid(String ticket, PhoneNumber phone, OtpPurpose purpose) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        if (!isWellFormed(ticket)) {
            return false;
        }
        String key = key(ticket);
        String stored = redis.call(() -> redis.template().opsForValue().get(key));
        return Pepper.same(bindingPart(stored), binding(phone, purpose));
    }

    /**
     * Uses up the ticket. Answers {@code true} only if it existed, had not expired and belongs to
     * this phone and purpose; it works no second time either way.
     *
     * @param ticket what the client sent; anything that is not a ticket answers {@code false}
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public boolean consume(String ticket, PhoneNumber phone, OtpPurpose purpose) {
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        if (!isWellFormed(ticket)) {
            return false;
        }
        String key = key(ticket);
        String stored = redis.call(() -> redis.template().opsForValue().getAndDelete(key));
        return Pepper.same(bindingPart(stored), binding(phone, purpose));
    }

    /**
     * The phone of a ticket for this purpose, without using it up: for a step whose client sends
     * only the ticket, to check everything before {@link #consumePhone}. Empty for anything that is
     * not a valid ticket of this purpose.
     *
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public Optional<PhoneNumber> peekPhone(String ticket, OtpPurpose purpose) {
        Objects.requireNonNull(purpose, "purpose");
        if (!isWellFormed(ticket)) {
            return Optional.empty();
        }
        String key = key(ticket);
        return phoneOf(ticket, purpose, redis.call(() -> redis.template().opsForValue().get(key)));
    }

    /**
     * Uses up the ticket and gives its phone, if it existed, had not expired and was issued for
     * this purpose. Like {@link #consume}, it works no second time either way, also when the
     * purpose was wrong.
     *
     * @throws com.elitecloakroom.api.redis.RedisUnavailableException if Redis is down
     */
    public Optional<PhoneNumber> consumePhone(String ticket, OtpPurpose purpose) {
        Objects.requireNonNull(purpose, "purpose");
        if (!isWellFormed(ticket)) {
            return Optional.empty();
        }
        String key = key(ticket);
        return phoneOf(
                ticket,
                purpose,
                redis.call(() -> redis.template().opsForValue().getAndDelete(key)));
    }

    private static boolean allowed(Duration validFor) {
        return validFor.compareTo(SHORTEST) >= 0 && validFor.compareTo(LONGEST) <= 0;
    }

    /** The HMAC at the start of a stored value, or {@code null}. */
    private static String bindingPart(String stored) {
        if (stored == null) {
            return null;
        }
        int separator = stored.indexOf(SEPARATOR);
        return separator < 0 ? stored : stored.substring(0, separator);
    }

    /**
     * Opens the phone in a stored value with the key of the ticket. The HMAC must match it for this
     * purpose too, so a value cannot be used for another purpose.
     */
    private Optional<PhoneNumber> phoneOf(String ticket, OtpPurpose purpose, String stored) {
        if (stored == null) {
            return Optional.empty();
        }
        int separator = stored.indexOf(SEPARATOR);
        if (separator < 0) {
            return Optional.empty();
        }
        Optional<PhoneNumber> phone = unseal(ticket, purpose, stored.substring(separator + 1));
        if (phone.isEmpty()
                || !Pepper.same(stored.substring(0, separator), binding(phone.get(), purpose))) {
            return Optional.empty();
        }
        return phone;
    }

    private String seal(String ticket, OtpPurpose purpose, PhoneNumber phone) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            byte[] sealed =
                    cipher(Cipher.ENCRYPT_MODE, ticket, purpose, iv)
                            .doFinal(phone.e164().getBytes(StandardCharsets.US_ASCII));
            byte[] all = new byte[iv.length + sealed.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(sealed, 0, all, iv.length, sealed.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(all);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-GCM is not available", impossible);
        }
    }

    private static Optional<PhoneNumber> unseal(String ticket, OtpPurpose purpose, String text) {
        try {
            byte[] all = Base64.getUrlDecoder().decode(text);
            if (all.length <= IV_BYTES) {
                return Optional.empty();
            }
            byte[] iv = Arrays.copyOf(all, IV_BYTES);
            byte[] plain =
                    cipher(Cipher.DECRYPT_MODE, ticket, purpose, iv)
                            .doFinal(all, IV_BYTES, all.length - IV_BYTES);
            return Optional.of(PhoneNumber.parse(new String(plain, StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException | IllegalArgumentException broken) {
            return Optional.empty();
        }
    }

    /**
     * AES-256-GCM with a key derived from the ticket (SHA-256 of a label and the ticket) and the
     * purpose as associated data. The ticket has 256 random bits, so the key needs no secret of the
     * server; the key of Redis is a hash of the ticket with another label.
     */
    private static Cipher cipher(int mode, String ticket, OtpPurpose purpose, byte[] iv)
            throws GeneralSecurityException {
        byte[] key =
                MessageDigest.getInstance("SHA-256")
                        .digest(
                                ("elite-cloak-room/verified-phone-ticket/v1/" + ticket)
                                        .getBytes(StandardCharsets.US_ASCII));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(purpose.name().getBytes(StandardCharsets.US_ASCII));
        return cipher;
    }

    private static boolean isWellFormed(String ticket) {
        return ticket != null && WELL_FORMED.matcher(ticket).matches();
    }

    /**
     * {@code ecr:ticket:<SHA-256 of the ticket>}. The ticket is random, so a fast hash is enough.
     */
    private String key(String ticket) {
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(ticket.getBytes(StandardCharsets.US_ASCII));
            return redis.key(
                    "ticket", Base64.getUrlEncoder().withoutPadding().encodeToString(hash));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    private String binding(PhoneNumber phone, OtpPurpose purpose) {
        return pepper.hmacText(Pepper.Use.OTP, "ticket", purpose.name(), phone.e164());
    }

    @Override
    public String toString() {
        return "VerifiedPhoneTickets[validFor=" + validFor + "]";
    }
}
