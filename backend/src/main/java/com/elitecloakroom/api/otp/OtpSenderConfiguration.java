package com.elitecloakroom.api.otp;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Chooses the {@link OtpSender} from {@code app.otp.sender}. */
@Configuration(proxyBeanMethods = false)
class OtpSenderConfiguration {

    @Bean
    OtpSender otpSender(OtpProperties properties) {
        return switch (properties.sender()) {
            case DISABLED -> new DisabledOtpSender();
            case LOG -> {
                if (!properties.allowLogSender()) {
                    throw new IllegalStateException(
                            "app.otp.sender is log, but app.otp.allow-log-sender is not true. The"
                                    + " log sender writes codes to the log and is for development"
                                    + " and the staging server only.");
                }
                yield new LoggingOtpSender();
            }
        };
    }
}
