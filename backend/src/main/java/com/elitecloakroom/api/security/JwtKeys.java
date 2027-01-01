package com.elitecloakroom.api.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The HS256 keys of the access tokens: the current one, which signs, and optionally the previous
 * one, which is still accepted while its tokens run out (15 minutes after a change).
 *
 * <p>Each key has a key ID ({@code kid}) made from a hash of the key, so a token names the key that
 * signed it and a new key needs no other setting. The ID reveals nothing useful about the key.
 */
public final class JwtKeys {

    /** HS256 needs a key at least as long as its hash: 256 bits. */
    static final int MIN_BYTES = 32;

    static final String CURRENT = "JWT_SECRET";
    static final String PREVIOUS = "JWT_SECRET_PREVIOUS";

    private static final Logger log = LoggerFactory.getLogger(JwtKeys.class);

    private final OctetSequenceKey current;
    private final JWKSet verificationKeys;

    private JwtKeys(OctetSequenceKey current, OctetSequenceKey previous) {
        this.current = current;
        List<com.nimbusds.jose.jwk.JWK> keys = new ArrayList<>(List.of(current));
        if (previous != null && !previous.getKeyID().equals(current.getKeyID())) {
            keys.add(previous);
        }
        this.verificationKeys = new JWKSet(keys);
    }

    /**
     * @param secret base64 of the current key ({@code JWT_SECRET}), or empty
     * @param previous base64 of the previous key ({@code JWT_SECRET_PREVIOUS}), or empty
     * @param randomIfMissing make a random key when {@code secret} is empty, instead of failing
     * @throws InvalidJwtSecretException when a key is missing, not base64 or too short
     */
    public static JwtKeys of(String secret, String previous, boolean randomIfMissing) {
        OctetSequenceKey current;
        if (isBlank(secret)) {
            if (!randomIfMissing) {
                throw new InvalidJwtSecretException(
                        CURRENT + " is not set. The API needs it to sign access tokens.");
            }
            log.warn(
                    "{} is not set: access tokens are signed with a random key that is new at every"
                            + " start. Never do this on a server.",
                    CURRENT);
            byte[] random = new byte[MIN_BYTES];
            new SecureRandom().nextBytes(random);
            current = key(random);
        } else {
            current = key(decode(CURRENT, secret));
        }
        OctetSequenceKey old = isBlank(previous) ? null : key(decode(PREVIOUS, previous));
        return new JwtKeys(current, old);
    }

    /** The key that signs new tokens. */
    OctetSequenceKey current() {
        return current;
    }

    /** The keys that tokens may be signed with: the current one and the previous one. */
    JWKSet verificationKeys() {
        return verificationKeys;
    }

    /** Accepts base64 with or without padding, in the normal or the URL alphabet. */
    private static byte[] decode(String name, String value) {
        String normalized = value.strip().replace('-', '+').replace('_', '/');
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(normalized);
        } catch (IllegalArgumentException notBase64) {
            // The message of the decoder quotes a character of the key, so it is not passed on.
            throw new InvalidJwtSecretException(name + " is not valid base64.");
        }
        if (bytes.length < MIN_BYTES) {
            throw new InvalidJwtSecretException(
                    name
                            + " is too short: it has "
                            + bytes.length
                            + " bytes, and HS256 needs at least "
                            + MIN_BYTES
                            + ".");
        }
        return bytes;
    }

    private static OctetSequenceKey key(byte[] secret) {
        return new OctetSequenceKey.Builder(secret)
                .keyID(keyId(secret))
                .algorithm(JWSAlgorithm.HS256)
                .keyUse(KeyUse.SIGNATURE)
                .build();
    }

    /** 96 bits of a SHA-256 hash of the key, with a fixed prefix so it is used for nothing else. */
    private static String keyId(byte[] secret) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("elite-cloak-room jwt kid\n".getBytes(StandardCharsets.US_ASCII));
            byte[] hash = digest.digest(secret);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java has SHA-256", impossible);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Only the key IDs. */
    @Override
    public String toString() {
        return "JwtKeys[current=" + current.getKeyID() + "]";
    }
}
