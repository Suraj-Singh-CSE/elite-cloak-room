package com.elitecloakroom.api.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.user.PhoneNumber;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * The rules of {@code app.environment}: required on a server, the staging overrides on staging
 * only, the log OTP sender and the OTP test numbers never in production and live Razorpay keys only
 * there.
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

    private static Deployment withTestNumbers(String environment, List<String> numbers) {
        return new Deployment(environment, "", false, "disabled", false, numbers);
    }

    @Test
    void acceptsOtpTestNumbersOnStagingAndDevelopment() {
        for (String name : List.of("staging", "development")) {
            Deployment read =
                    withTestNumbers(
                            name, List.of("+919000000001", " 9000000002 ", "09000000003", ""));
            assertThat(read.otpTestNumbers())
                    .containsExactly(
                            PhoneNumber.parse("+919000000001"),
                            PhoneNumber.parse("+919000000002"),
                            PhoneNumber.parse("+919000000003"));
        }
        assertThat(withTestNumbers("staging", List.of()).otpTestNumbers()).isEmpty();
        assertThat(deployment("production", "").otpTestNumbers()).isEmpty();
    }

    @Test
    void refusesOtpTestNumbersInProductionWithoutRepeatingThem() {
        assertThatThrownBy(() -> withTestNumbers("production", List.of("+919000000001")))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("APP_OTP_TEST_NUMBERS")
                .hasMessageContaining("production")
                .satisfies(
                        failure -> {
                            assertThat(failure.getMessage()).doesNotContain("9000000001");
                            assertThat(((DeploymentEnvironmentException) failure).action())
                                    .contains("Remove APP_OTP_TEST_NUMBERS")
                                    .doesNotContain("9000000001");
                        });
        // Only blank entries: nothing is set, so production starts.
        assertThatNoException()
                .isThrownBy(
                        () ->
                                new Deployment(
                                        "production",
                                        "",
                                        false,
                                        "disabled",
                                        false,
                                        List.of("", " ")));
    }

    @Test
    void refusesAnInvalidOtpTestNumberAndNamesItsPosition() {
        assertThatThrownBy(
                        () ->
                                withTestNumbers(
                                        "staging", List.of("+919000000001", "12345", "9000000003")))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("APP_OTP_TEST_NUMBERS")
                .hasMessageContaining("Entry 2 (12345)");
        // A number of another country, and text that is not a number at all (not repeated).
        assertThatThrownBy(() -> withTestNumbers("staging", List.of("+14155550100")))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("Entry 1");
        assertThatThrownBy(() -> withTestNumbers("development", List.of("fake log line")))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("Entry 1")
                .message()
                .doesNotContain("fake log line");
    }

    @Test
    void allowsAtMostTenOtpTestNumbers() {
        List<String> ten =
                IntStream.rangeClosed(1, 10)
                        .mapToObj(i -> "+9190000000" + String.format("%02d", i))
                        .toList();
        assertThat(withTestNumbers("staging", ten).otpTestNumbers()).hasSize(10);
        List<String> eleven = new ArrayList<>(ten);
        eleven.add("+919000000011");
        assertThatThrownBy(() -> withTestNumbers("staging", eleven))
                .isInstanceOf(DeploymentEnvironmentException.class)
                .hasMessageContaining("11 test numbers")
                .hasMessageContaining("at most 10");
        // The same number twice counts once.
        List<String> repeated = new ArrayList<>(ten);
        repeated.add("9000000001");
        assertThat(withTestNumbers("staging", repeated).otpTestNumbers()).hasSize(10);
    }

    @Test
    void readsTheOtpTestNumbersFromTheEnvironmentVariable() {
        StandardEnvironment environment = new StandardEnvironment();
        environment
                .getPropertySources()
                .addFirst(
                        new SystemEnvironmentPropertySource(
                                "test-"
                                        + StandardEnvironment
                                                .SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                Map.of(
                                        "APP_ENVIRONMENT",
                                        "staging",
                                        "APP_OTP_TEST_NUMBERS",
                                        "+919000000001,+919000000002,+919000000003,+919000000004,"
                                                + "+919000000005")));
        assertThat(new Deployment(environment).otpTestNumbers())
                .extracting(PhoneNumber::e164)
                .containsExactly(
                        "+919000000001",
                        "+919000000002",
                        "+919000000003",
                        "+919000000004",
                        "+919000000005");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void readsTheOtpTestNumbersOfTheApplication(CapturedOutput output) {
        // As APP_OTP_TEST_NUMBERS gives them: one text, separated by commas.
        new ApplicationContextRunner()
                .withUserConfiguration(DeploymentCheck.class)
                .withPropertyValues(
                        "app.environment=staging",
                        "app.otp.test-numbers=+919000000001,+919000000002")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context.getBean(Deployment.class).otpTestNumbers())
                                    .containsExactly(
                                            PhoneNumber.parse("+919000000001"),
                                            PhoneNumber.parse("+919000000002"));
                        });
        // One warning with the count, never the numbers.
        assertThat(output.getAll())
                .contains("2 OTP test number(s) are set (app.otp.test-numbers)")
                .doesNotContain("9000000001", "9000000002");
        new ApplicationContextRunner()
                .withUserConfiguration(DeploymentCheck.class)
                .withPropertyValues(
                        "app.environment=production", "app.otp.test-numbers=+919000000001")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            FailureAnalysis analysis =
                                    new DeploymentEnvironmentFailureAnalyzer()
                                            .analyze(context.getStartupFailure());
                            assertThat(analysis).isNotNull();
                            assertThat(analysis.getDescription())
                                    .contains("APP_OTP_TEST_NUMBERS", "production")
                                    .doesNotContain("9000000001");
                            assertThat(analysis.getAction())
                                    .contains("Remove APP_OTP_TEST_NUMBERS");
                        });
    }

    @Test
    void readsTheSettingsOfTheApplication() {
        new ApplicationContextRunner()
                .withUserConfiguration(DeploymentCheck.class)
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
                .withUserConfiguration(DeploymentCheck.class)
                .withPropertyValues(
                        "app.environment=production", "app.payments.allow-live-keys=true")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void theStartFailsWithAnExplanation() {
        new ApplicationContextRunner()
                .withUserConfiguration(DeploymentCheck.class)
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
                .withUserConfiguration(DeploymentCheck.class)
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .isInstanceOf(DeploymentEnvironmentException.class)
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
