package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class RazorpaySignaturesTest {

    private static final byte[] SECRET =
            ("SIGSECRET" + "s".repeat(16)).getBytes(StandardCharsets.UTF_8);

    @Test
    void matchesAKnownHmac() {
        // HMAC-SHA256("key", "The quick brown fox jumps over the lazy dog"), from RFC test sets.
        assertThat(
                        RazorpaySignatures.hmacHex(
                                "key".getBytes(StandardCharsets.UTF_8),
                                "The quick brown fox jumps over the lazy dog"
                                        .getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    @Test
    void checksTheCheckoutSignatureOfOrderAndPayment() {
        String signature =
                RazorpaySignatures.hmacHex(
                        SECRET, "order_A1|pay_B2".getBytes(StandardCharsets.UTF_8));

        assertThat(RazorpaySignatures.checkoutValid("order_A1", "pay_B2", signature, SECRET))
                .isTrue();
        assertThat(
                        RazorpaySignatures.checkoutValid(
                                "order_A1", "pay_B2", signature.toUpperCase(Locale.ROOT), SECRET))
                .isTrue();
        assertThat(RazorpaySignatures.checkoutValid("order_A1", "pay_B3", signature, SECRET))
                .isFalse();
        assertThat(RazorpaySignatures.checkoutValid("order_A2", "pay_B2", signature, SECRET))
                .isFalse();
        assertThat(
                        RazorpaySignatures.checkoutValid(
                                "order_A1",
                                "pay_B2",
                                signature,
                                "other".getBytes(StandardCharsets.UTF_8)))
                .isFalse();
        assertThat(RazorpaySignatures.checkoutValid("order_A1", "pay_B2", null, SECRET)).isFalse();
        assertThat(
                        RazorpaySignatures.checkoutValid(
                                "order_A1", "pay_B2", signature.substring(2), SECRET))
                .isFalse();
        assertThat(RazorpaySignatures.checkoutValid(null, "pay_B2", signature, SECRET)).isFalse();
    }

    @Test
    void checksTheWebhookSignatureOfTheRawBody() {
        byte[] body = "{\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);
        String signature = RazorpaySignatures.hmacHex(SECRET, body);

        assertThat(RazorpaySignatures.webhookValid(body, signature, SECRET)).isTrue();
        assertThat(
                        RazorpaySignatures.webhookValid(
                                "{\"event\": \"payment.captured\"}"
                                        .getBytes(StandardCharsets.UTF_8),
                                signature,
                                SECRET))
                .isFalse();
        assertThat(RazorpaySignatures.webhookValid(body, "", SECRET)).isFalse();
        assertThat(RazorpaySignatures.webhookValid(body, "g".repeat(64), SECRET)).isFalse();
        assertThat(RazorpaySignatures.webhookValid(null, signature, SECRET)).isFalse();
    }
}
