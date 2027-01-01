package com.elitecloakroom.api.account;

import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.otp.OtpSender;
import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Keeps the codes in memory instead of sending them, so the tests can read them. */
class CapturingOtpSender implements OtpSender {

    record Sent(PhoneNumber phone, OtpPurpose purpose, String code) {}

    private final List<Sent> sent = new ArrayList<>();
    volatile RuntimeException failure;

    @Override
    public synchronized void send(
            PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
        if (failure != null) {
            throw failure;
        }
        sent.add(new Sent(phone, purpose, code));
    }

    synchronized List<Sent> sent() {
        return List.copyOf(sent);
    }

    synchronized String lastCode() {
        return sent.getLast().code();
    }

    synchronized void clear() {
        sent.clear();
        failure = null;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        CapturingOtpSender capturingOtpSender() {
            return new CapturingOtpSender();
        }
    }
}
