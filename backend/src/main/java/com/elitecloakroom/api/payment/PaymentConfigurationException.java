package com.elitecloakroom.api.payment;

/**
 * The Razorpay settings are missing or not allowed. The message names environment variables only,
 * never their values.
 */
public class PaymentConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    PaymentConfigurationException(String message) {
        super(message);
    }
}
