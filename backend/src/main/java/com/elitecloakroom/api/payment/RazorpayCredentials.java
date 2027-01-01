package com.elitecloakroom.api.payment;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The Razorpay keys, checked once at the start. The API does not start when online payment is on
 * and a key is missing, when a key is not of the right form, or with a live key unless {@code
 * app.payments.allow-live-keys} is true. Every message names the variable, never its value.
 *
 * <p>With online payment off the keys are optional: without {@code RAZORPAY_KEY_ID} and {@code
 * RAZORPAY_KEY_SECRET} nothing can be paid, and without {@code RAZORPAY_WEBHOOK_SECRET} the webhook
 * answers 503.
 */
public final class RazorpayCredentials {

    static final String KEY_ID = "RAZORPAY_KEY_ID";
    static final String KEY_SECRET = "RAZORPAY_KEY_SECRET";
    static final String WEBHOOK_SECRET = "RAZORPAY_WEBHOOK_SECRET";

    /** Razorpay makes secrets of 24 characters; a webhook secret is chosen by us. */
    static final int MIN_SECRET_LENGTH = 16;

    private static final Pattern KEY_ID_FORM = Pattern.compile("rzp_(test|live)_[A-Za-z0-9]{6,40}");
    private static final String LIVE_PREFIX = "rzp_live_";

    private final String keyId;
    private final byte[] keySecret;
    private final byte[] webhookSecret;
    private final URI baseUrl;

    private RazorpayCredentials(String keyId, String keySecret, String webhookSecret, URI baseUrl) {
        this.keyId = keyId;
        this.keySecret = keySecret == null ? null : keySecret.getBytes(StandardCharsets.UTF_8);
        this.webhookSecret =
                webhookSecret == null ? null : webhookSecret.getBytes(StandardCharsets.UTF_8);
        this.baseUrl = baseUrl;
    }

    /**
     * @param onlinePayment whether {@code features.onlinePayment} is on
     * @throws PaymentConfigurationException if the API must not start with these settings
     */
    static RazorpayCredentials check(PaymentProperties properties, boolean onlinePayment) {
        PaymentProperties.Razorpay razorpay = properties.razorpay();
        String keyId = blankToNull(razorpay.keyId());
        String keySecret = blankToNull(razorpay.keySecret());
        String webhookSecret = blankToNull(razorpay.webhookSecret());

        if (onlinePayment) {
            List<String> missing = new ArrayList<>();
            if (keyId == null) {
                missing.add(KEY_ID);
            }
            if (keySecret == null) {
                missing.add(KEY_SECRET);
            }
            if (webhookSecret == null) {
                missing.add(WEBHOOK_SECRET);
            }
            if (!missing.isEmpty()) {
                throw new PaymentConfigurationException(
                        "Online payment is switched on (features.onlinePayment), but "
                                + String.join(", ", missing)
                                + (missing.size() == 1 ? " is" : " are")
                                + " not set.");
            }
        }
        if ((keyId == null) != (keySecret == null)) {
            throw new PaymentConfigurationException(
                    KEY_ID + " and " + KEY_SECRET + " must be set together.");
        }
        if (keyId != null) {
            if (!KEY_ID_FORM.matcher(keyId).matches()) {
                throw new PaymentConfigurationException(
                        KEY_ID + " is not a Razorpay key id (rzp_test_...).");
            }
            if (keyId.startsWith(LIVE_PREFIX) && !properties.allowLiveKeys()) {
                throw new PaymentConfigurationException(
                        KEY_ID
                                + " is a live key. Razorpay runs in test mode only in Phase 3: use"
                                + " the test key (rzp_test_...), or set"
                                + " app.payments.allow-live-keys=true once live payments are"
                                + " approved.");
            }
            if (keySecret.length() < MIN_SECRET_LENGTH) {
                throw new PaymentConfigurationException(
                        KEY_SECRET + " is shorter than " + MIN_SECRET_LENGTH + " characters.");
            }
        }
        if (webhookSecret != null && webhookSecret.length() < MIN_SECRET_LENGTH) {
            throw new PaymentConfigurationException(
                    WEBHOOK_SECRET + " is shorter than " + MIN_SECRET_LENGTH + " characters.");
        }
        checkBaseUrl(razorpay.baseUrl());
        return new RazorpayCredentials(keyId, keySecret, webhookSecret, razorpay.baseUrl());
    }

    /** HTTPS, or plain HTTP only to this computer (the fake Razorpay of the tests). */
    private static void checkBaseUrl(URI url) {
        String scheme = url.getScheme();
        String host = url.getHost();
        boolean valid =
                host != null
                        && url.getRawUserInfo() == null
                        && url.getRawQuery() == null
                        && url.getRawFragment() == null
                        && ("https".equals(scheme) || ("http".equals(scheme) && isLoopback(host)));
        if (!valid) {
            throw new PaymentConfigurationException(
                    "app.payments.razorpay.base-url must be an https address (http only for"
                            + " 127.0.0.1 or localhost in tests).");
        }
    }

    private static boolean isLoopback(String host) {
        if ("localhost".equals(host)) {
            return true;
        }
        if (!host.matches("[0-9.]+|\\[[0-9a-fA-F:]+\\]")) {
            return false;
        }
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        } catch (UnknownHostException invalid) {
            return false;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** Whether orders can be made: the key id and its secret are set. */
    public boolean canMakeOrders() {
        return keyId != null;
    }

    /** Whether webhooks can be checked: the webhook secret is set. */
    public boolean canCheckWebhooks() {
        return webhookSecret != null;
    }

    /** The public key id for the checkout, or {@code null}. */
    public String keyId() {
        return keyId;
    }

    /** Whether the key is a test key. */
    public boolean isTestMode() {
        return keyId != null && !keyId.startsWith(LIVE_PREFIX);
    }

    URI baseUrl() {
        return baseUrl;
    }

    /** The secret of the key, for the API and the checkout signature. Never log it. */
    byte[] keySecret() {
        if (keySecret == null) {
            throw new IllegalStateException("The Razorpay key is not set");
        }
        return keySecret.clone();
    }

    /** The webhook secret. Never log it. */
    byte[] webhookSecret() {
        if (webhookSecret == null) {
            throw new IllegalStateException("The Razorpay webhook secret is not set");
        }
        return webhookSecret.clone();
    }

    @Override
    public String toString() {
        return "RazorpayCredentials[hidden]";
    }
}
