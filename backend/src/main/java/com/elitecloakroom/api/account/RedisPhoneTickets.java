package com.elitecloakroom.api.account;

import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.user.PhoneNumber;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * {@link PhoneTickets} in Redis. TEMPORARY: see the TODO of {@link PhoneTickets}.
 *
 * <ul>
 *   <li>A ticket is 256 random bits (43 characters of URL-safe Base64). It is never stored.
 *   <li>The key is SHA-256 of the purpose and the ticket, so a ticket of one purpose is not found
 *       for another, and a copy of Redis does not give the tickets.
 *   <li>The value is the phone number and the end of the ticket, encrypted with AES-256-GCM under a
 *       key derived from the ticket itself: a copy of Redis reveals no phone number, and nobody
 *       without the ticket can change the value without notice.
 *   <li>Redis deletes the key after {@code app.account.ticket-valid-for}; the end in the value is
 *       checked against the clock of the API as well.
 *   <li>{@link #consume} uses {@code GETDEL}, one step in Redis: a ticket works once.
 * </ul>
 */
@Component
class RedisPhoneTickets implements PhoneTickets {

    private static final int TICKET_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final Pattern TICKET = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final RedisCommands redis;
    private final Clock clock;
    private final Duration validFor;
    private final SecureRandom random = new SecureRandom();

    RedisPhoneTickets(RedisCommands redis, Clock clock, AccountProperties properties) {
        this.redis = redis;
        this.clock = clock;
        this.validFor = properties.ticketValidFor();
    }

    @Override
    public String issue(PhoneNumber phone, OtpPurpose purpose) {
        byte[] bytes = new byte[TICKET_BYTES];
        random.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = clock.instant().plus(validFor);
        String value = encrypt(ticket, purpose, phone.e164() + "|" + expiresAt.toEpochMilli());
        String key = key(ticket, purpose);
        Boolean stored =
                redis.call(() -> redis.template().opsForValue().setIfAbsent(key, value, validFor));
        if (!Boolean.TRUE.equals(stored)) {
            // 256 random bits do not repeat; this would mean a broken random generator.
            throw new IllegalStateException("A ticket with the same key exists");
        }
        return ticket;
    }

    @Override
    public Optional<PhoneNumber> peek(String ticket, OtpPurpose purpose) {
        if (!wellFormed(ticket)) {
            return Optional.empty();
        }
        String key = key(ticket, purpose);
        return read(ticket, purpose, redis.call(() -> redis.template().opsForValue().get(key)));
    }

    @Override
    public Optional<PhoneNumber> consume(String ticket, OtpPurpose purpose) {
        if (!wellFormed(ticket)) {
            return Optional.empty();
        }
        String key = key(ticket, purpose);
        return read(
                ticket,
                purpose,
                redis.call(() -> redis.template().opsForValue().getAndDelete(key)));
    }

    @Override
    public Duration validFor() {
        return validFor;
    }

    private Optional<PhoneNumber> read(String ticket, OtpPurpose purpose, String value) {
        if (value == null) {
            return Optional.empty();
        }
        Optional<String> plain = decrypt(ticket, purpose, value);
        if (plain.isEmpty()) {
            return Optional.empty();
        }
        String[] parts = plain.get().split("\\|", 2);
        if (parts.length != 2
                || !clock.instant().isBefore(Instant.ofEpochMilli(Long.parseLong(parts[1])))) {
            return Optional.empty();
        }
        return Optional.of(PhoneNumber.parse(parts[0]));
    }

    private static boolean wellFormed(String ticket) {
        return ticket != null && TICKET.matcher(ticket).matches();
    }

    private String key(String ticket, OtpPurpose purpose) {
        return redis.key("ticket", text(digest("id", purpose.name(), ticket)));
    }

    private String encrypt(String ticket, OtpPurpose purpose, String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, ticket, purpose, iv);
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return text(ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-GCM is not available", impossible);
        }
    }

    private Optional<String> decrypt(String ticket, OtpPurpose purpose, String value) {
        try {
            byte[] all = Base64.getUrlDecoder().decode(value);
            if (all.length <= IV_BYTES) {
                return Optional.empty();
            }
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(all, 0, iv, 0, IV_BYTES);
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, ticket, purpose, iv);
            byte[] plain = cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES);
            return Optional.of(new String(plain, StandardCharsets.UTF_8));
        } catch (GeneralSecurityException | IllegalArgumentException broken) {
            return Optional.empty();
        }
    }

    private static Cipher cipher(int mode, String ticket, OtpPurpose purpose, byte[] iv)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                mode,
                new SecretKeySpec(digest("enc", ticket), "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(purpose.name().getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    /** SHA-256 of the parts, each with its length first, under a label of this class. */
    private static byte[] digest(String... parts) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (String part : prepend("elite-cloak-room/phone-ticket/v1", parts)) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                sha.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                sha.update(bytes);
            }
            return sha.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }

    private static String[] prepend(String first, String[] rest) {
        String[] all = new String[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }

    private static String text(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public String toString() {
        return "RedisPhoneTickets[" + validFor + "]";
    }
}
