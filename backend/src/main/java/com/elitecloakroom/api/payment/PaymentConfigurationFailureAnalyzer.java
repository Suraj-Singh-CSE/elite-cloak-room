package com.elitecloakroom.api.payment;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains how to set the Razorpay keys when the API cannot start. Never prints a value. */
class PaymentConfigurationFailureAnalyzer
        extends AbstractFailureAnalyzer<PaymentConfigurationException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, PaymentConfigurationException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Set RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET as environment"
                        + " variables, with the test keys of the Razorpay Dashboard (Test mode)."
                        + " Never write them in a file of the repository. Or switch"
                        + " features.onlinePayment off. See docs/payments.md.",
                cause);
    }
}
