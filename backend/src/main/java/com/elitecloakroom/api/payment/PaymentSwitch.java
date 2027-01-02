package com.elitecloakroom.api.payment;

import com.elitecloakroom.api.settings.BusinessSettings;
import org.springframework.stereotype.Component;

/**
 * Whether students may pay online: {@code features.onlinePayment} of settings.json. While it is
 * off, starting a payment and checking a checkout answer 503 {@code payments-unavailable}. The
 * webhook still works whenever its secret is set, so a payment made before the switch went off is
 * still confirmed or refunded.
 *
 * <p>A class of its own so that the tests can switch it on without another settings file.
 */
@Component
public class PaymentSwitch {

    private final BusinessSettings settings;

    PaymentSwitch(BusinessSettings settings) {
        this.settings = settings;
    }

    public boolean isOn() {
        return settings.features().onlinePayment();
    }
}
