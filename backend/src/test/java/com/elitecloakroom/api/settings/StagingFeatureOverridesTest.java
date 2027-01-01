package com.elitecloakroom.api.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.environment.Deployment;
import com.elitecloakroom.api.environment.DeploymentEnvironmentException;
import com.elitecloakroom.api.payment.PaymentSwitch;
import com.elitecloakroom.api.settings.BusinessSettings.Features;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

/**
 * The business settings as the API uses them: settings.json, with APP_STAGING_FEATURE_OVERRIDES
 * switched on for the staging server only.
 */
class StagingFeatureOverridesTest {

    private final ApplicationContextRunner api =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(
                            Deployment.class,
                            BusinessSettingsConfiguration.class,
                            PaymentSwitch.class);

    @Test
    void theCommittedFileKeepsOnlinePaymentOff() {
        assertThat(TestSettings.current().features().onlinePayment()).isFalse();
    }

    @Test
    void stagingSwitchesOnlinePaymentOnAndNothingElse() {
        Features file = TestSettings.current().features();
        api.withPropertyValues(
                        "app.environment=staging", "app.staging-feature-overrides=onlinePayment")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            BusinessSettings settings = context.getBean(BusinessSettings.class);
                            assertThat(settings.features())
                                    .isEqualTo(
                                            new Features(
                                                    file.groupBooking(),
                                                    file.customPlan(),
                                                    file.packing(),
                                                    file.sameDay(),
                                                    file.earlyBird(),
                                                    file.referral(),
                                                    true,
                                                    file.googleLogin()));
                            assertThat(context.getBean(PaymentSwitch.class).isOn()).isTrue();
                            // Everything else is the file as it is.
                            BusinessSettings current = TestSettings.current();
                            assertThat(settings.withFeatures(current.features()))
                                    .isEqualTo(current);
                        });
    }

    @Test
    void withoutOverridesTheFileIsUsedAsItIs() {
        for (String environment : new String[] {"development", "staging", "production"}) {
            api.withPropertyValues("app.environment=" + environment)
                    .run(
                            context -> {
                                assertThat(context).hasNotFailed();
                                assertThat(context.getBean(BusinessSettings.class))
                                        .isEqualTo(TestSettings.current());
                                assertThat(context.getBean(PaymentSwitch.class).isOn()).isFalse();
                            });
        }
    }

    @Test
    void productionNeverStartsWithAnOverride() {
        api.withPropertyValues(
                        "app.environment=production", "app.staging-feature-overrides=onlinePayment")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure())
                                    .hasRootCauseInstanceOf(DeploymentEnvironmentException.class);
                        });
    }
}
