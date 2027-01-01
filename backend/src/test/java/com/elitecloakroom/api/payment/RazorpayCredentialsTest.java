package com.elitecloakroom.api.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The start of the API with the Razorpay keys: it fails fast, without printing a value, when online
 * payment is on and a key is missing, and it refuses a live key in Phase 3.
 */
class RazorpayCredentialsTest {

    private static final String KEY_ID = "rzp_test_" + "C".repeat(14);
    private static final String LIVE_KEY_ID = "rzp_live_" + "L".repeat(14);
    private static final String KEY_SECRET = "CREDKEYSECRET" + "m".repeat(12);
    private static final String WEBHOOK_SECRET = "CREDHOOKSECRET" + "n".repeat(18);

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PaymentProperties.class)
    static class Switch {

        static boolean on;

        @Bean
        PaymentSwitch paymentSwitch() {
            return new PaymentSwitch(null) {
                @Override
                public boolean isOn() {
                    return on;
                }
            };
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }
    }

    private static ApplicationContextRunner runner(boolean on, String... properties) {
        Switch.on = on;
        List<String> all =
                new ArrayList<>(
                        List.of(
                                "app.payments.razorpay.base-url=https://api.razorpay.com",
                                "app.payments.razorpay.connect-timeout=5s",
                                "app.payments.razorpay.read-timeout=10s",
                                "app.payments.start-per-user=20",
                                "app.payments.verify-per-user=30",
                                "app.payments.user-window=15m",
                                "app.payments.webhook-per-ip-per-minute=600"));
        all.addAll(List.of(properties));
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(Switch.class, PaymentConfiguration.class)
                .withPropertyValues(all.toArray(String[]::new));
    }

    private static String keyId(String value) {
        return "app.payments.razorpay.key-id=" + value;
    }

    private static String keySecret(String value) {
        return "app.payments.razorpay.key-secret=" + value;
    }

    private static String webhookSecret(String value) {
        return "app.payments.razorpay.webhook-secret=" + value;
    }

    /** The explanation a developer sees when the API does not start. */
    private static String explanation(Throwable failure) {
        FailureAnalysis analysis = new PaymentConfigurationFailureAnalyzer().analyze(failure);
        assertThat(analysis).as("analysed").isNotNull();
        return analysis.getDescription() + "\n" + analysis.getAction();
    }

    @Test
    void startsWithTestKeysWhenOnlinePaymentIsOn() {
        runner(true, keyId(KEY_ID), keySecret(KEY_SECRET), webhookSecret(WEBHOOK_SECRET))
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            RazorpayCredentials credentials =
                                    context.getBean(RazorpayCredentials.class);
                            assertThat(credentials.canMakeOrders()).isTrue();
                            assertThat(credentials.canCheckWebhooks()).isTrue();
                            assertThat(credentials.isTestMode()).isTrue();
                            assertThat(credentials.keyId()).isEqualTo(KEY_ID);
                            assertThat(credentials.toString()).doesNotContain(KEY_SECRET);
                            assertThat(context.getBean(PaymentProperties.class).toString())
                                    .doesNotContain(KEY_SECRET, WEBHOOK_SECRET);
                            assertThat(context.getBean(RazorpayClient.class).toString())
                                    .doesNotContain(KEY_SECRET);
                        });
    }

    @Test
    void startsWithoutKeysWhileOnlinePaymentIsOff() {
        runner(false)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            RazorpayCredentials credentials =
                                    context.getBean(RazorpayCredentials.class);
                            assertThat(credentials.canMakeOrders()).isFalse();
                            assertThat(credentials.canCheckWebhooks()).isFalse();
                        });
    }

    @Test
    void failsFastWhenAKeyIsMissingWithoutPrintingTheOthers() {
        runner(true, keyId(KEY_ID), keySecret(KEY_SECRET))
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            Throwable failure = context.getStartupFailure();
                            String text = explanation(failure);
                            assertThat(text)
                                    .contains("RAZORPAY_WEBHOOK_SECRET is not set")
                                    .doesNotContain(KEY_SECRET, KEY_ID);
                            assertThat(stackOf(failure)).doesNotContain(KEY_SECRET);
                        });
        runner(true)
                .run(
                        context ->
                                assertThat(explanation(context.getStartupFailure()))
                                        .contains(
                                                "RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET,"
                                                        + " RAZORPAY_WEBHOOK_SECRET are not set"));
        runner(true, keyId(KEY_ID), keySecret("   "), webhookSecret(WEBHOOK_SECRET))
                .run(
                        context ->
                                assertThat(explanation(context.getStartupFailure()))
                                        .contains("RAZORPAY_KEY_SECRET is not set")
                                        .doesNotContain(WEBHOOK_SECRET));
    }

    @Test
    void refusesALiveKeyUnlessAllowed() {
        runner(true, keyId(LIVE_KEY_ID), keySecret(KEY_SECRET), webhookSecret(WEBHOOK_SECRET))
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            String text = explanation(context.getStartupFailure());
                            assertThat(text)
                                    .contains("RAZORPAY_KEY_ID is a live key", "test mode")
                                    .doesNotContain(LIVE_KEY_ID, KEY_SECRET);
                        });
        // Also while online payment is off: a live key never sits in a test setup.
        runner(false, keyId(LIVE_KEY_ID), keySecret(KEY_SECRET))
                .run(context -> assertThat(context).hasFailed());
        runner(
                        true,
                        keyId(LIVE_KEY_ID),
                        keySecret(KEY_SECRET),
                        webhookSecret(WEBHOOK_SECRET),
                        "app.payments.allow-live-keys=true")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context.getBean(RazorpayCredentials.class).isTestMode())
                                    .isFalse();
                        });
    }

    @Test
    void refusesKeysOfTheWrongForm() {
        List<String[]> wrong =
                List.of(
                        new String[] {keyId("not-a-key"), keySecret(KEY_SECRET)},
                        new String[] {keyId(KEY_ID)},
                        new String[] {keySecret(KEY_SECRET)},
                        new String[] {keyId(KEY_ID), keySecret("tinyval")},
                        new String[] {webhookSecret("tinyval")},
                        new String[] {"app.payments.razorpay.base-url=http://api.razorpay.com"},
                        new String[] {
                            "app.payments.razorpay.base-url=https://user:pw@api.razorpay.com"
                        });
        for (String[] properties : wrong) {
            runner(false, properties)
                    .run(
                            context -> {
                                assertThat(context).as(String.join(" ", properties)).hasFailed();
                                assertThat(explanation(context.getStartupFailure()))
                                        .doesNotContain(KEY_SECRET, "not-a-key", "tinyval");
                            });
        }
        runner(false, "app.payments.razorpay.base-url=http://127.0.0.1:9999")
                .run(context -> assertThat(context).hasNotFailed());
    }

    private static String stackOf(Throwable failure) {
        StringBuilder text = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            text.append(cause).append('\n');
        }
        return text.toString();
    }
}
