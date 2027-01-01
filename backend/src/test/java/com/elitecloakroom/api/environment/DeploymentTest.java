package com.elitecloakroom.api.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * The rules of {@code app.environment}: required on a server, the staging overrides on staging
 * only, the log OTP sender never in production and live Razorpay keys only there.
 */
class DeploymentTest {

    private static Deployment deployment(String environment, String overrides) {
        return new Deployment(environment, overrides, false, "disabled", false);
    }

    @Test
    void isRequiredWithoutTheDevProfile() {
        for (String missing : new String[] {null, "", "  "}) {
            assertThatThrownBy(() -> deployment(missing, ""))
                    .isInstanceOf(DeploymentEnvironmentException.class)
                    .hasMessageContaining("APP_ENVIRONMENT")
                    .extracting(failure -> ((DeploymentEnvironmentException) failure).action())
                    .asString()
                    .contains("development, staging or production");
        }
    }

    @Test
    void theDevProfileMeansDevelopment() {
        Deployment dev = new Deployment("", "", true, "log", false);
        assertThat(dev.environment()).isEqualTo(AppEnvironment.DEVELOPMENT);
        assertThat(new Deployment("development", "", true, "log", false).environment())
                .isEqualTo(AppEnvironment.DEVELOPMENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"development", "staging", "production", " staging "})
    void acceptsTheThreeNames(String name) {
        assertThat(deployment(name, "").environment().id()).isEqualTo(name.strip());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Staging", "PRODUCTION", "prod", "dev", "test", "staging,production"})
    void refusesAnyOtherNameWithoutRepeatingIt(String name) {
        assertThatThrownBy(() -> deployment(name, ""))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("is not valid")
                .message()
                .doesNotContain(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"staging", "production"})
    void refusesTheDevProfileOnAServer(String name) {
        assertThatThrownBy(() -> new Deployment(name, "", true, "disabled", false))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("dev profile")
                .extracting(failure -> ((DeploymentEnvironmentException) failure).action())
                .asString()
                .contains("SPRING_PROFILES_ACTIVE");
    }

    @Test
    void stagingMaySwitchOnlinePaymentOn() {
        Deployment staging = deployment("staging", "onlinePayment");
        assertThat(staging.stagingFeatureOverrides()).containsExactly("onlinePayment");
        // Spaces, empty entries and repeats change nothing.
        assertThat(
                        deployment("staging", " onlinePayment , ,onlinePayment,")
                                .stagingFeatureOverrides())
                .containsExactly("onlinePayment");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", ",", " , "})
    void noOverridesIsAllowedEverywhere(String overrides) {
        for (String name : List.of("development", "staging", "production")) {
            assertThat(deployment(name, overrides).stagingFeatureOverrides()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"production", "development"})
    void refusesOverridesOffStaging(String name) {
        assertThatThrownBy(() -> deployment(name, "onlinePayment"))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("APP_STAGING_FEATURE_OVERRIDES")
                .hasMessageContaining("is " + name)
                .extracting(failure -> ((DeploymentEnvironmentException) failure).action())
                .asString()
                .contains("settings.json");
    }

    @Test
    void refusesFeaturesThatTheWebsiteReads() {
        for (String feature :
                List.of(
                        "packing",
                        "sameDay",
                        "earlyBird",
                        "referral",
                        "groupBooking",
                        "customPlan")) {
            assertThatThrownBy(() -> deployment("staging", "onlinePayment," + feature))
                    .isInstanceOf(DeploymentEnvironmentException.class)
                    .hasMessageContaining(feature)
                    .hasMessageContaining("the website reads it");
        }
    }

    @Test
    void refusesUnknownNamesAndRepeatsOnlyPlainOnes() {
        assertThatThrownBy(() -> deployment("staging", "payments"))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("payments")
                .hasMessageContaining("is not a feature");
        // A name is matched exactly, with its case.
        assertThatThrownBy(() -> deployment("staging", "onlinepayment"))
                .isInstanceOf(DeploymentEnvironmentException.class);
        assertThatThrownBy(() -> deployment("staging", "onlinePayment=true"))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .message()
                .doesNotContain("=true");
        assertThatThrownBy(() -> deployment("staging", "x\nERROR fake log line"))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .message()
                .doesNotContain("fake log line");
    }

    @Test
    void refusesTheLogOtpSenderInProduction() {
        assertThatThrownBy(() -> new Deployment("production", "", false, "log", false))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("app.otp.sender is log");
        assertThatThrownBy(() -> new Deployment("production", "", false, " LOG ", false))
                .isInstanceOf(DeploymentEnvironmentException.class);
        assertThatNoException()
                .isThrownBy(() -> new Deployment("production", "", false, "disabled", false));
        assertThatNoException()
                .isThrownBy(() -> new Deployment("staging", "", false, "log", false));
        assertThatNoException()
                .isThrownBy(() -> new Deployment("development", "", false, "log", false));
    }

    @Test
    void allowsLiveRazorpayKeysOnlyInProduction() {
        for (String name : List.of("development", "staging")) {
            assertThatThrownBy(() -> new Deployment(name, "", false, "disabled", true))
                    .isInstanceOf(DeploymentEnvironmentException.class)
                    .hasMessageContaining("app.payments.allow-live-keys is true")
                    .hasMessageContaining("is " + name);
        }
        assertThatNoException()
                .isThrownBy(() -> new Deployment("production", "", false, "disabled", true));
    }

    @Test
    void readsTheSettingsOfTheApplication() {
        new ApplicationContextRunner()
                .withUserConfiguration(Deployment.class)
                .withPropertyValues(
                        "app.environment=staging",
                        "app.staging-feature-overrides=onlinePayment",
                        "app.otp.sender=log")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            Deployment read = context.getBean(Deployment.class);
                            assertThat(read.environment()).isEqualTo(AppEnvironment.STAGING);
                            assertThat(read.stagingFeatureOverrides())
                                    .containsExactly("onlinePayment");
                        });
        new ApplicationContextRunner()
                .withUserConfiguration(Deployment.class)
                .withPropertyValues(
                        "app.environment=production", "app.payments.allow-live-keys=true")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void theStartFailsWithAnExplanation() {
        new ApplicationContextRunner()
                .withUserConfiguration(Deployment.class)
                .withPropertyValues(
                        "app.environment=production", "app.staging-feature-overrides=onlinePayment")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            FailureAnalysis analysis =
                                    new DeploymentEnvironmentFailureAnalyzer()
                                            .analyze(context.getStartupFailure());
                            assertThat(analysis).isNotNull();
                            assertThat(analysis.getDescription())
                                    .contains("APP_STAGING_FEATURE_OVERRIDES", "production");
                            assertThat(analysis.getAction())
                                    .contains("settings.json", "docs/deploy-staging.md");
                        });
        new ApplicationContextRunner()
                .withUserConfiguration(Deployment.class)
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasRootCauseInstanceOf(
                                                DeploymentEnvironmentException.class)
                                        .rootCause()
                                        .hasMessageContaining("APP_ENVIRONMENT"));
    }

    @Test
    void theExplanationIsRegistered() throws IOException {
        List<String> files = new ArrayList<>();
        Enumeration<URL> found =
                getClass().getClassLoader().getResources("META-INF/spring.factories");
        while (found.hasMoreElements()) {
            try (InputStream content = found.nextElement().openStream()) {
                files.add(new String(content.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(files)
                .anyMatch(
                        file ->
                                file.contains(FailureAnalyzer.class.getName())
                                        && file.contains(
                                                DeploymentEnvironmentFailureAnalyzer.class
                                                        .getName()));
    }
}
