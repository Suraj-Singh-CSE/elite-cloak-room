package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;

/**
 * Delivers a code to a phone. The slot for an SMS provider: the client will choose MSG91 or Twilio
 * once the sender ID and templates are registered under India's DLT rules. See docs/decisions.md.
 *
 * <p>An implementation must not log the code or the whole number, and must throw {@link
 * OtpDeliveryException} when it cannot deliver, so the caller does not wait for a message that
 * never comes.
 */
public interface OtpSender {

    void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor);
}
