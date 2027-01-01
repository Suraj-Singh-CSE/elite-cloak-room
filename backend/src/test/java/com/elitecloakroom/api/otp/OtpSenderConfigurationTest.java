package com.elitecloakroom.api.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@ExtendWith(OutputCaptureExtension.class)
class OtpSenderConfigurationTest {

    private static final PhoneNumber PHONE = PhoneNumber.parse("9876543210");

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OtpProperties.class)
    @Import(OtpSenderConfiguration.class)
    static class Setup {}

    private final ApplicationContextRunner api =
            new ApplicationContextRunner()
                    .withUserConfiguration(Setup.class)
                    .withPropertyValues(
                            "app.otp.valid-for=5m",
                            "app.otp.max-attempts=5",
                            "app.otp.resend-cooldown=30s",
                            "app.otp.per-phone-per-hour=5",
                            "app.otp.per-phone-per-day=10",
                            "app.otp.per-ip-per-hour=20",
                            "app.otp.verify-per-ip-per-hour=30");

    @Test
    void theDefaultSenderFailsClosed() {
        api.withPropertyValues("app.otp.sender=disabled")
                .run(
                        context -> {
                            OtpSender sender = context.getBean(OtpSender.class);
                            assertThat(sender).isInstanceOf(DisabledOtpSender.class);
                            assertThatThrownBy(
                                            () ->
                                                    sender.send(
                                                            PHONE,
                                                            OtpPurpose.LOGIN,
                                                            "123456",
                                                            Duration.ofMinutes(5)))
                                    .isInstanceOf(OtpDeliveryException.class);
                        });
    }

    @Test
    void theLogSenderNeedsASecondSwitch() {
        api.withPropertyValues("app.otp.sender=log")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasRootCauseMessage(
                                                "app.otp.sender is log, but"
                                                        + " app.otp.allow-log-sender is not true."
                                                        + " The log sender writes codes to the"
                                                        + " log and is for development and the"
                                                        + " staging server only."));
    }

    @Test
    void theLogSenderWarnsAtStartAndWritesTheCode(CapturedOutput output) {
        api.withPropertyValues("app.otp.sender=log", "app.otp.allow-log-sender=true")
                .run(
                        context -> {
                            assertThat(output)
                                    .contains("OTP codes are written to the log")
                                    .contains("never use this on a server with real users");
                            OtpSender sender = context.getBean(OtpSender.class);
                            assertThat(sender).isInstanceOf(LoggingOtpSender.class);
                            sender.send(PHONE, OtpPurpose.LOGIN, "042917", Duration.ofMinutes(5));
                            assertThat(output)
                                    .contains("042917", "+91********10")
                                    .doesNotContain("9876543210");
                        });
    }

    @Test
    void refusesOutOfRangeNumbers() {
        api.withPropertyValues("app.otp.sender=disabled", "app.otp.max-attempts=0")
                .run(context -> assertThat(context).hasFailed());
    }
}
