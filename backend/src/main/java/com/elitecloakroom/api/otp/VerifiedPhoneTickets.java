package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.PhoneNumber;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Single-use tickets that prove a phone number was verified with an OTP code a short time ago. The
 * step after the code (finishing a sign-up, setting a new password) needs the ticket, not the code
 * again.
 *
 * <ul>
 *   <li>A ticket is 256 random bits from {@link SecureRandom}, 43 characters of URL-safe Base64.
 *   <li>Redis keeps only the SHA-256 of the ticket (in the key) and an HMAC of the purpose and the
 *       phone with the server secret (the value), never the ticket or the number. A copy of Redis
 *       cannot be used to finish a step, and does not reveal the phone.
 *   <li>A ticket is bound to its phone and purpose: one for {@code SIGN_UP} does not reset a
 *       password, and one for a phone does not work for another.
 *   <li>It expires after {@code app.verified-phone-tickets.valid-for} (15 minutes).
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
        if (validFor.compareTo(Duration.ofMinutes(1)) < 0
                || validFor.compareTo(Duration.ofHours(1)) > 0) {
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
        Objects.requireNonNull(phone, "phone");
        Objects.requireNonNull(purpose, "purpose");
        byte[] bytes = new byte[TICKET_BYTES];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String key = key(ticket);
        String binding = binding(phone, purpose);
        // NX: a ticket never replaces another one. With 256 random bits this cannot happen.
        Boolean stored =
                redis.call(
                        () -> redis.template().opsForValue().setIfAbsent(key, binding, validFor));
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
        return Pepper.same(stored, binding(phone, purpose));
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
        return Pepper.same(stored, binding(phone, purpose));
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
