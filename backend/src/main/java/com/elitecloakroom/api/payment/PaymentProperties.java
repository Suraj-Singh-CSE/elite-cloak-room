package com.elitecloakroom.api.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Payments with Razorpay, from {@code app.payments} in application.yaml. The three secrets come
 * only from the environment ({@code RAZORPAY_KEY_ID}, {@code RAZORPAY_KEY_SECRET}, {@code
 * RAZORPAY_WEBHOOK_SECRET}); {@link RazorpayCredentials} checks them. They carry no validation
 * annotation on purpose: a refused value would be printed in the error of the start.
 *
 * @param allowLiveKeys whether a live key ({@code rzp_live_...}) may be used. {@code false}: Phase
 *     3 runs Razorpay in test mode only
 * @param startPerUser payments started per user in {@code userWindow}
 * @param verifyPerUser checkout answers checked per user in {@code userWindow}
 * @param userWindow the window of the two limits per user
 * @param webhookPerIpPerMinute webhooks per client address in any minute, a loose limit
 */
@Validated
@ConfigurationProperties("app.payments")
public record PaymentProperties(
        boolean allowLiveKeys,
        @NotNull @Valid Razorpay razorpay,
        @Min(1) @Max(100) int startPerUser,
        @Min(1) @Max(100) int verifyPerUser,
        @NotNull Duration userWindow,
        @Min(1) @Max(1000) int webhookPerIpPerMinute) {

    /**
     * @param keyId {@code rzp_test_...}; not secret (the checkout gets it), but set like the others
     * @param keySecret the secret of the key, for the API and the checkout signature
     * @param webhookSecret the secret typed in the Razorpay Dashboard for the webhook
     * @param baseUrl {@code https://api.razorpay.com}; a fake server in the tests
     * @param connectTimeout the longest wait to connect to Razorpay
     * @param readTimeout the longest wait for an answer of Razorpay
     */
    public record Razorpay(
            String keyId,
            String keySecret,
            String webhookSecret,
            @NotNull URI baseUrl,
            @NotNull Duration connectTimeout,
            @NotNull Duration readTimeout) {

        /** Never the secrets. */
        @Override
        public String toString() {
            return "Razorpay[baseUrl=" + baseUrl + ", secrets hidden]";
        }
    }
}
