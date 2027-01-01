package com.elitecloakroom.api.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Makes refresh tokens and their hashes. A token is 256 random bits from {@link SecureRandom}, in
 * base64url without padding (43 characters). Only its SHA-256 hash is stored: the token is random,
 * so a slow password hash is not needed.
 */
final class RefreshTokens {

    static final int TOKEN_BYTES = 32;

    /** 32 bytes in base64url without padding. The last character carries only 4 bits. */
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]");

    private static final SecureRandom RANDOM = new SecureRandom();

    private RefreshTokens() {}

    static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Whether a value from a client can be a token at all, before the database is asked. */
    static boolean isWellFormed(String token) {
        return token != null && FORMAT.matcher(token).matches();
    }

    /** SHA-256 of the text of the token. */
    static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java has SHA-256", impossible);
        }
    }
}
