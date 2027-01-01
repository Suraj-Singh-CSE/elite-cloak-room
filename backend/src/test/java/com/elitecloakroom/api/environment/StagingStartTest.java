package com.elitecloakroom.api.environment;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.payment.PaymentSwitch;
import com.elitecloakroom.api.settings.BusinessSettings;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The whole API starts as the staging server does (deploy/staging/compose.staging.yaml): as
 * staging, with online payment switched on by APP_STAGING_FEATURE_OVERRIDES, the test keys of
 * Razorpay and the OTP codes in the log. The rules themselves are in DeploymentTest.
 */
@SpringBootTest(
        properties = {
            "app.environment=staging",
            "app.staging-feature-overrides=onlinePayment",
            "app.otp.sender=log",
            "app.otp.allow-log-sender=true"
        })
class StagingStartTest {

    @DynamicPropertySource
    static void razorpay(DynamicPropertyRegistry registry) {
        // Made at run time, so nothing in the repository looks like a key.
        registry.add("RAZORPAY_KEY_ID", () -> "rzp_test_" + "S".repeat(14));
        registry.add("RAZORPAY_KEY_SECRET", () -> "STAGEKEYSECRET" + "k".repeat(12));
        registry.add("RAZORPAY_WEBHOOK_SECRET", () -> "STAGEHOOKSECRET" + "w".repeat(18));
    }

    @Autowired private Deployment deployment;
    @Autowired private BusinessSettings settings;
    @Autowired private PaymentSwitch onlinePayment;

    @Test
    void startsAsStagingWithOnlinePaymentOn() {
        assertThat(deployment.environment()).isEqualTo(AppEnvironment.STAGING);
        assertThat(settings.features().onlinePayment()).isTrue();
        assertThat(onlinePayment.isOn()).isTrue();
    }
}
