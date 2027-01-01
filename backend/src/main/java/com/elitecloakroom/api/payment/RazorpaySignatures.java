package com.elitecloakroom.api.payment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The two signatures of Razorpay, both HMAC-SHA256 in lower-case hex, compared in a time that does
 * not depend on where they differ:
 *
 * <ul>
 *   <li>the checkout: of {@code order_id + "|" + payment_id}, with the key secret;
 *   <li>the webhook ({@code X-Razorpay-Signature}): of the raw body, byte for byte, with the
 *       webhook secret. It is checked before the body is read as JSON.
 * </ul>
 */
final class RazorpaySignatures {

    private static final String ALGORITHM = "HmacSHA256";
    private static final Pattern HEX_SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    private RazorpaySignatures() {}

    static boolean checkoutValid(
            String orderId, String paymentId, String signature, byte[] keySecret) {
        if (orderId == null || paymentId == null) {
            return false;
        }
        byte[] data = (orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8);
        return matches(hmac(keySecret, data), signature);
    }

    static boolean webhookValid(byte[] body, String signature, byte[] webhookSecret) {
        if (body == null) {
            return false;
        }
        return matches(hmac(webhookSecret, body), signature);
    }

    /** HMAC-SHA256 in lower-case hex: what Razorpay sends. */
    static String hmacHex(byte[] key, byte[] data) {
        return HexFormat.of().formatHex(hmac(key, data));
    }

    private static boolean matches(byte[] expected, String signature) {
        if (signature == null || !HEX_SHA256.matcher(signature).matches()) {
            return false;
        }
        byte[] given = HexFormat.of().parseHex(signature.toLowerCase(Locale.ROOT));
        return MessageDigest.isEqual(expected, given);
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(data);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }
}
