package com.elitecloakroom.api.otp;

import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;

/**
 * The default: no provider is set up, so every code is refused with 503. A server without a real
 * provider therefore fails loudly instead of pretending to send.
 */
class DisabledOtpSender implements OtpSender {

    @Override
    public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
        throw new OtpDeliveryException(
                "No OTP sender is set up (app.otp.sender is disabled). Configure an SMS provider.");
    }
}
