package com.elitecloakroom.api.payment;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Checks the Razorpay keys at the start and makes the client. */
@Configuration(proxyBeanMethods = false)
class PaymentConfiguration {

    @Bean
    RazorpayCredentials razorpayCredentials(PaymentProperties properties, PaymentSwitch onOff) {
        return RazorpayCredentials.check(properties, onOff.isOn());
    }

    @Bean
    RazorpayClient razorpayClient(
            RazorpayCredentials credentials, PaymentProperties properties, JsonMapper jsonMapper) {
        return new RazorpayClient(
                credentials,
                properties.razorpay().connectTimeout(),
                properties.razorpay().readTimeout(),
                jsonMapper);
    }
}
