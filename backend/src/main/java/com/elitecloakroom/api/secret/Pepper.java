package com.elitecloakroom.api.secret;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The server secret {@code APP_PEPPER}, used to hash values that must not be stored as they are:
 * phone numbers and IP addresses in rate limits, OTP codes, and handover codes of visits (which are
 * also encrypted with a key derived from it). A copy of Redis without this secret does not reveal
 * them, and a 6-digit code cannot be found by trying all million values.
 *
 * <p>Each {@link Use} gets its own key, derived from the secret, so a hash made for one use never
 * matches one made for another. The parts of a value are written with their length first, so {@code
 * ("ab", "c")} and {@code ("a", "bc")} give different hashes.
 */
@Component
public class Pepper {

    /** Shortest accepted secret. {@code openssl rand -hex 32} makes one of 64 characters. */
    static final int MIN_LENGTH = 32;

    private static final String ALGORITHM = "HmacSHA256";

    /** What a hash is for. The name is part of the derived key: never rename a constant. */
    public enum Use {
        RATE_LIMIT,
        OTP,
        /** The HMAC of a handover code of a visit (part 4.0), to check it. */
        HANDOVER_CODE,
        /** The AES-256 key that encrypts a handover code, one per visit (part 4.0). */
        HANDOVER_CODE_KEY
    }

    private final Map<Use, SecretKeySpec> keys = new EnumMap<>(Use.class);

    Pepper(@Value("${app.pepper:}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new MissingPepperException("APP_PEPPER is not set.");
        }
        if (secret.strip().length() < MIN_LENGTH) {
            throw new MissingPepperException(
                    "APP_PEPPER is shorter than " + MIN_LENGTH + " characters.");
        }
        SecretKeySpec master =
                new SecretKeySpec(secret.strip().getBytes(StandardCharsets.UTF_8), ALGORITHM);
        for (Use use : Use.values()) {
            byte[] derived =
                    mac(master)
                            .doFinal(
                                    ("elite-cloak-room/" + use.name() + "/v1")
                                            .getBytes(StandardCharsets.UTF_8));
            keys.put(use, new SecretKeySpec(derived, ALGORITHM));
        }
    }

    /** HMAC-SHA256 of the parts, with the key of this use. */
    public byte[] hmac(Use use, String... parts) {
        Objects.requireNonNull(use, "use");
        Mac mac = mac(keys.get(use));
        for (String part : parts) {
            byte[] bytes = Objects.requireNonNull(part, "part").getBytes(StandardCharsets.UTF_8);
            mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            mac.update(bytes);
        }
        return mac.doFinal();
    }

    /** {@link #hmac} as URL-safe Base64 without padding (43 characters), for keys and values. */
    public String hmacText(Use use, String... parts) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(use, parts));
    }

    /** Compares two hashes in a time that does not depend on where they differ. */
    public static boolean same(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private static Mac mac(SecretKeySpec key) {
        try {
            // A Mac is not thread-safe; a new one per call is cheap.
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac;
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }

    @Override
    public String toString() {
        return "Pepper[hidden]";
    }
}
